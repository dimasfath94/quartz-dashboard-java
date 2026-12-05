package com.corescheduler.jobs;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

@Component
public class ProcessJobHandler implements JobHandler {

    private static final int MAX_CAPTURE_BYTES = 16384;
    private static final int MAX_ARGUMENTS = 100;

    private final String allowedRoots;
    private final long defaultTimeoutSeconds;

    public ProcessJobHandler(
            @Value("${core-scheduler.executors.process.allowed-roots:}") String allowedRoots,
            @Value("${core-scheduler.executors.process.default-timeout-seconds:60}") long defaultTimeoutSeconds) {
        if (defaultTimeoutSeconds < 1 || defaultTimeoutSeconds > 86400) {
            throw new IllegalArgumentException("Default process timeout must be between 1 and 86400 seconds");
        }
        this.allowedRoots = allowedRoots;
        this.defaultTimeoutSeconds = defaultTimeoutSeconds;
    }

    @Override
    public String getType() {
        return "process";
    }

    @Override
    public void validate(Map<String, Object> parameters) {
        executable(parameters);
        arguments(parameters.get("arguments"), "arguments");
        arguments(parameters.get("prefixArguments"), "prefixArguments");
        long timeout = number(parameters.get("timeoutSeconds"), defaultTimeoutSeconds, "timeoutSeconds");
        if (timeout < 1 || timeout > 86400) {
            throw new IllegalArgumentException("Process timeoutSeconds must be between 1 and 86400");
        }
        allowedPath(string(parameters.get("executable"), "executable"), false, true);
        optionalAllowedDirectory(parameters.get("workingDirectory"), "workingDirectory");
        optionalAllowedPath(parameters.get("scriptPath"), "scriptPath");
    }

    @Override
    public void execute(Map<String, Object> parameters, String scheduleId) throws Exception {
        validate(parameters);
        String executable = string(parameters.get("executable"), "executable");
        List<String> command = new ArrayList<String>();
        command.add(allowedPath(executable, false, true).toString());
        command.addAll(arguments(parameters.get("prefixArguments"), "prefixArguments"));
        Object scriptPath = parameters.get("scriptPath");
        if (scriptPath != null) {
            command.add(allowedPath(string(scriptPath, "scriptPath"), false, false).toString());
        }
        command.addAll(arguments(parameters.get("arguments"), "arguments"));

        ProcessBuilder builder = new ProcessBuilder(command);
        Object workingDirectory = parameters.get("workingDirectory");
        if (workingDirectory != null && !workingDirectory.toString().trim().isEmpty()) {
            builder.directory(allowedPath(workingDirectory.toString(), true, false).toFile());
        }
        Process process = builder.start();
        ExecutorService streamReaders = Executors.newFixedThreadPool(2);
        Future<String> stdout = streamReaders.submit(new StreamCapture(process.getInputStream()));
        Future<String> stderr = streamReaders.submit(new StreamCapture(process.getErrorStream()));
        long timeout = number(parameters.get("timeoutSeconds"), defaultTimeoutSeconds, "timeoutSeconds");
        try {
            if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
                throw new IllegalStateException("Process job exceeded its configured timeout");
            }
            String standardOutput = capturedOutput(stdout);
            String standardError = capturedOutput(stderr);
            if (process.exitValue() != 0) {
                throw new IllegalStateException("Process job exited with code " + process.exitValue()
                        + " (captured stderr characters: " + standardError.length() + ")");
            }
            org.slf4j.LoggerFactory.getLogger(ProcessJobHandler.class)
                    .info("Process job completed: scheduleId={}, exitCode={}, capturedOutputCharacters={}",
                            scheduleId, process.exitValue(), standardOutput.length());
        } finally {
            streamReaders.shutdownNow();
            closeQuietly(process.getInputStream());
            closeQuietly(process.getErrorStream());
        }
    }

    private List<Path> getAllowedRoots() {
        List<Path> roots = new ArrayList<Path>();
        if (allowedRoots != null && !allowedRoots.trim().isEmpty()) {
            for (String root : allowedRoots.split(java.util.regex.Pattern.quote(FileSeparator.VALUE))) {
                if (!root.trim().isEmpty()) {
                    try {
                        roots.add(Paths.get(root.trim()).toRealPath());
                    } catch (IOException exception) {
                        throw new IllegalStateException("Configured process allowlist root is unavailable", exception);
                    }
                }
            }
        }
        if (roots.isEmpty()) {
            throw new IllegalArgumentException(
                    "Process jobs are disabled until SCHEDULER_PROCESS_ALLOWED_ROOTS is configured");
        }
        return roots;
    }

    private Path allowedPath(String value, boolean directory, boolean requireExecutable) {
        Path candidate;
        try {
            candidate = Paths.get(value).toRealPath();
        } catch (IOException | RuntimeException exception) {
            throw new IllegalArgumentException("Configured process path does not exist: " + value, exception);
        }
        boolean insideRoot = false;
        for (Path root : getAllowedRoots()) {
            if (candidate.startsWith(root)) {
                insideRoot = true;
                break;
            }
        }
        if (!insideRoot) {
            throw new IllegalArgumentException("Process path must be inside an operator-configured allowlist root");
        }
        if (directory ? !Files.isDirectory(candidate) : !Files.isRegularFile(candidate)) {
            throw new IllegalArgumentException(directory
                    ? "Process working directory must be a directory"
                    : "Process executable or script must be a file");
        }
        if (requireExecutable && !Files.isExecutable(candidate)) {
            throw new IllegalArgumentException("Configured process executable is not executable");
        }
        return candidate;
    }

    private void optionalAllowedDirectory(Object value, String name) {
        if (value != null && !value.toString().trim().isEmpty()) {
            allowedPath(string(value, name), true, false);
        }
    }

    private void optionalAllowedPath(Object value, String name) {
        if (value != null && !value.toString().trim().isEmpty()) {
            allowedPath(string(value, name), false, false);
        }
    }

    private String executable(Map<String, Object> parameters) {
        return string(parameters.get("executable"), "executable");
    }

    private List<String> arguments(Object value, String name) {
        if (value == null) {
            return java.util.Collections.emptyList();
        }
        if (!(value instanceof List)) {
            throw new IllegalArgumentException(name + " must be an array of strings");
        }
        List<?> supplied = (List<?>) value;
        if (supplied.size() > MAX_ARGUMENTS) {
            throw new IllegalArgumentException(name + " must not contain more than " + MAX_ARGUMENTS + " values");
        }
        List<String> values = new ArrayList<String>(supplied.size());
        int totalCharacters = 0;
        for (Object item : supplied) {
            if (!(item instanceof String)) {
                throw new IllegalArgumentException(name + " must be an array of strings");
            }
            String argument = (String) item;
            totalCharacters += argument.length();
            if (argument.length() > 4096 || totalCharacters > 24000) {
                throw new IllegalArgumentException(name + " exceeds the supported command-line size");
            }
            values.add(argument);
        }
        return values;
    }

    private long number(Object value, long defaultValue, String name) {
        if (value == null) {
            return defaultValue;
        }
        if (!(value instanceof Number)) {
            throw new IllegalArgumentException(name + " must be a number");
        }
        return ((Number) value).longValue();
    }

    private String string(Object value, String name) {
        if (!(value instanceof String) || ((String) value).trim().isEmpty()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return ((String) value).trim();
    }

    private String capturedOutput(Future<String> output)
            throws InterruptedException, ExecutionException, java.util.concurrent.TimeoutException {
        return output.get(5, TimeUnit.SECONDS);
    }

    private void closeQuietly(InputStream stream) {
        try {
            stream.close();
        } catch (IOException ignored) {
            // Closing a completed process stream is best-effort cleanup.
        }
    }

    private static final class StreamCapture implements Callable<String> {
        private final InputStream stream;

        private StreamCapture(InputStream stream) {
            this.stream = stream;
        }

        @Override
        public String call() throws IOException {
            ByteArrayOutputStream captured = new ByteArrayOutputStream();
            byte[] buffer = new byte[2048];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                int remaining = MAX_CAPTURE_BYTES - captured.size();
                if (remaining > 0) {
                    captured.write(buffer, 0, Math.min(remaining, count));
                }
            }
            return new String(captured.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static final class FileSeparator {
        private static final String VALUE = java.io.File.pathSeparator;
    }
}

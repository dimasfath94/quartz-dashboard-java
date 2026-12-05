package com.corescheduler.config;

import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.boot.autoconfigure.quartz.QuartzProperties;
import org.springframework.boot.autoconfigure.quartz.SchedulerFactoryBeanCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.scheduling.quartz.SpringBeanJobFactory;
import org.quartz.spi.TriggerFiredBundle;
import com.corescheduler.jobs.SchedulerExecutionHistoryListener;
import com.corescheduler.config.runtime.RuntimeSettings;
import com.corescheduler.config.runtime.RuntimeSettingsService;
import com.corescheduler.service.ExecutionHistoryService;

import java.util.Properties;

@Configuration
public class QuartzConfiguration {

    @Bean
    @DependsOn("flyway")
    public SchedulerFactoryBeanCustomizer schedulerFactoryBeanCustomizer(
            final AutowireCapableBeanFactory beanFactory,
            final QuartzProperties quartzProperties,
            final RuntimeSettingsService runtimeSettingsService,
            final ExecutionHistoryService executionHistoryService) {
        return schedulerFactory -> {
            schedulerFactory.setJobFactory(new SpringBeanJobFactory() {
                @Override
                protected Object createJobInstance(TriggerFiredBundle bundle) throws Exception {
                    Object job = super.createJobInstance(bundle);
                    beanFactory.autowireBean(job);
                    return job;
                }
            });
            schedulerFactory.setGlobalJobListeners(
                    new SchedulerExecutionHistoryListener(executionHistoryService));
            schedulerFactory.setQuartzProperties(buildQuartzProperties(quartzProperties, runtimeSettingsService));
        };
    }

    private Properties buildQuartzProperties(
            QuartzProperties quartzProperties, RuntimeSettingsService runtimeSettingsService) {
        RuntimeSettings settings = runtimeSettingsService.getSettings();
        Properties properties = new Properties();
        properties.putAll(quartzProperties.getProperties());
        properties.setProperty("org.quartz.threadPool.threadCount",
                Integer.toString(settings.getQuartzThreadCount()));
        properties.setProperty("org.quartz.threadPool.threadPriority",
                Integer.toString(settings.getQuartzThreadPriority()));
        properties.setProperty("org.quartz.jobStore.isClustered",
                Boolean.toString(settings.isQuartzClustered()));
        properties.setProperty("org.quartz.jobStore.clusterCheckinInterval",
                Long.toString(settings.getQuartzClusterCheckinInterval()));
        properties.setProperty("org.quartz.jobStore.misfireThreshold",
                Long.toString(settings.getQuartzMisfireThreshold()));
        return properties;
    }
}

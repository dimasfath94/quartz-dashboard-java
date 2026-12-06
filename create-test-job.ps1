[CmdletBinding()]
param(
    [string]$BaseUrl = "http://localhost:8080"
)

$ErrorActionPreference = "Stop"
$baseUri = [Uri]$BaseUrl
if (-not $baseUri.IsAbsoluteUri -or @("http", "https") -notcontains $baseUri.Scheme) {
    throw "BaseUrl must be an absolute HTTP or HTTPS URL."
}
$BaseUrl = $baseUri.AbsoluteUri.TrimEnd("/")
$webSession = New-Object Microsoft.PowerShell.Commands.WebRequestSession

function Get-CsrfToken {
    param(
        [string]$Url,
        [Microsoft.PowerShell.Commands.WebRequestSession]$Session
    )

    Invoke-WebRequest -Uri "$Url/" -Method Get -WebSession $Session -UseBasicParsing | Out-Null
    $csrfCookie = $Session.Cookies.GetCookies([Uri]$Url) |
        Where-Object { $_.Name -eq "XSRF-TOKEN" } |
        Select-Object -First 1

    if ($null -eq $csrfCookie) {
        throw "The scheduler did not provide an XSRF-TOKEN cookie."
    }

    return [Uri]::UnescapeDataString($csrfCookie.Value)
}

$csrfToken = Get-CsrfToken -Url $BaseUrl -Session $webSession
$authStatus = Invoke-RestMethod -Uri "$BaseUrl/api/v1/auth/status" `
    -Method Get -WebSession $webSession

if ($authStatus.loginRequired -and -not $authStatus.authenticated) {
    $username = $env:SCHEDULER_LOGIN_USERNAME
    $password = $env:SCHEDULER_LOGIN_PASSWORD

    if ([string]::IsNullOrWhiteSpace($username) -or [string]::IsNullOrWhiteSpace($password)) {
        throw "Login is required. Set SCHEDULER_LOGIN_USERNAME and SCHEDULER_LOGIN_PASSWORD in the scheduler process environment."
    }

    $loginBody = @{
        username = $username
        password = $password
    } | ConvertTo-Json

    Invoke-RestMethod -Uri "$BaseUrl/api/v1/auth/login" `
        -Method Post `
        -WebSession $webSession `
        -Headers @{ "X-XSRF-TOKEN" = $csrfToken } `
        -ContentType "application/json" `
        -Body $loginBody | Out-Null

    $csrfToken = Get-CsrfToken -Url $BaseUrl -Session $webSession
    $authStatus = Invoke-RestMethod -Uri "$BaseUrl/api/v1/auth/status" `
        -Method Get -WebSession $webSession

    if (-not $authStatus.authenticated) {
        throw "The scheduler login request completed, but the session is not authenticated."
    }
}

$suffix = [Guid]::NewGuid().ToString("N").Substring(0, 8)
$jobName = "Test from process script {0}-{1}" -f `
    [DateTime]::UtcNow.ToString("yyyyMMdd-HHmmssfff"), $suffix
$payload = @{
    name = $jobName
    groupName = "Testing"
    jobType = "log"
    parameters = @{
        message = "Created by create-test-job.ps1 at $([DateTime]::UtcNow.ToString('o'))"
    }
}
$json = $payload | ConvertTo-Json -Depth 10

$createdJob = Invoke-RestMethod -Uri "$BaseUrl/api/v1/jobs" `
    -Method Post `
    -WebSession $webSession `
    -Headers @{ "X-XSRF-TOKEN" = $csrfToken } `
    -ContentType "application/json" `
    -Body $json

Write-Output ("Created job '{0}' with ID {1}; state={2}; persistent triggers={3}." -f `
    $createdJob.name, $createdJob.id, $createdJob.state, $createdJob.triggers.Count)

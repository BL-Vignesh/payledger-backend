param(
    [Parameter(Mandatory = $true, Position = 0)]
    [ValidateSet(
        "customer_test",
        "merchant_test",
        "admin_test",
        "maker_test",
        "checker_test",
        "compliance_test",
        "finance_test",
        "auditor_test"
    )]
    [string]$User,
    [switch]$IdToken
)

$ErrorActionPreference = "Stop"

$users = @{
    customer_test   = @{ Realm = "payledger-customer"; Client = "payledger-customer-web"; Pass = "Customer@123" }
    merchant_test   = @{ Realm = "payledger-customer"; Client = "payledger-customer-web"; Pass = "Merchant@123" }
    admin_test      = @{ Realm = "payledger-staff";    Client = "payledger-staff-web";    Pass = "Admin@123" }
    maker_test      = @{ Realm = "payledger-staff";    Client = "payledger-staff-web";    Pass = "Maker@123" }
    checker_test    = @{ Realm = "payledger-staff";    Client = "payledger-staff-web";    Pass = "Checker@123" }
    compliance_test = @{ Realm = "payledger-staff";    Client = "payledger-staff-web";    Pass = "Compliance@123" }
    finance_test    = @{ Realm = "payledger-staff";    Client = "payledger-staff-web";    Pass = "Finance@123" }
    auditor_test    = @{ Realm = "payledger-staff";    Client = "payledger-staff-web";    Pass = "Auditor@123" }
}

$cfg = $users[$User]
$kcBase = "http://localhost:8180"
$redirectUri = "http://localhost:5173/callback"
$verifier = "PayLedgerPkceVerifier-" + [Guid]::NewGuid().ToString("N") + "-" + [Guid]::NewGuid().ToString("N")
$sha = [System.Security.Cryptography.SHA256]::Create().ComputeHash([System.Text.Encoding]::ASCII.GetBytes($verifier))
$challenge = [Convert]::ToBase64String($sha).TrimEnd('=').Replace('+', '-').Replace('/', '_')

$cookieFile = Join-Path $env:TEMP ("kc_pkce_" + [Guid]::NewGuid().ToString("N") + ".txt")
try {
    $authUrl = "$kcBase/realms/$($cfg.Realm)/protocol/openid-connect/auth" +
        "?client_id=$($cfg.Client)&response_type=code&scope=openid%20profile%20email" +
        "&redirect_uri=$([Uri]::EscapeDataString($redirectUri))" +
        "&code_challenge=$challenge&code_challenge_method=S256"

    $html = (curl.exe -s -c $cookieFile $authUrl) -join "`n"
    if (-not ($html -match 'action="([^"]+)"')) {
        throw "Could not load Keycloak login form from $authUrl"
    }
    $action = $matches[1] -replace '&amp;', '&'

    $headersOut = curl.exe -s -D - -o NUL -b $cookieFile -c $cookieFile -X POST $action `
        --data-urlencode "username=$User" `
        --data-urlencode "password=$($cfg.Pass)"

    $locLine = $headersOut | Where-Object { $_ -match '^location:' } | Select-Object -First 1
    if (-not ($locLine -match 'code=([^&\s]+)')) {
        throw "Login failed or authorization code missing in redirect: $locLine"
    }
    $code = $matches[1]

    $tok = Invoke-RestMethod -Method Post `
        -Uri "$kcBase/realms/$($cfg.Realm)/protocol/openid-connect/token" `
        -Body @{
            grant_type    = "authorization_code"
            client_id     = $cfg.Client
            code          = $code
            redirect_uri  = $redirectUri
            code_verifier = $verifier
        }

    $selectedToken = if ($IdToken) { $tok.id_token } else { $tok.access_token }
    $selectedToken | Set-Clipboard

    $kind = if ($IdToken) { "ID token" } else { "Access token" }
    Write-Output "$kind for '$User' ($($cfg.Realm)) copied to clipboard! (Expires in $($tok.expires_in)s)"
    Write-Output ""
    Write-Output $selectedToken
}
finally {
    Remove-Item $cookieFile -ErrorAction SilentlyContinue
}

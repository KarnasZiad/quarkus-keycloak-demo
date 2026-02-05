param(
  [string]$KeycloakUrl = "http://localhost:8080",
  [string]$Realm = "quarkus-realm",
  [string]$AdminUser = "admin",
  [string]$AdminPassword = "admin",
  [Parameter(Mandatory = $true)]
  [string]$Email
)

$ErrorActionPreference = "Stop"

function Get-AdminToken() {
  $token = Invoke-RestMethod -Method Post -Uri "$KeycloakUrl/realms/master/protocol/openid-connect/token" `
    -ContentType "application/x-www-form-urlencoded" `
    -Body @{ client_id = "admin-cli"; grant_type = "password"; username = $AdminUser; password = $AdminPassword }
  return $token.access_token
}

$kcToken = Get-AdminToken
$h = @{ Authorization = "Bearer $kcToken" }

$encoded = [System.Uri]::EscapeDataString($Email)
$users = Invoke-RestMethod -Uri "$KeycloakUrl/admin/realms/$Realm/users?email=$encoded&exact=true" -Headers $h
if (-not $users -or $users.Count -lt 1) {
  throw "User not found in realm '$Realm' for email '$Email'. Login with Google first."
}

$user = $users[0]
Write-Host "Keycloak user: id=$($user.id) username=$($user.username)"

# Keycloak 24.x exposes the list of federated identities, but does not provide a GET endpoint
# for fetching the per-provider broker token via the Admin REST API.
$federatedLinks = Invoke-RestMethod -Uri "$KeycloakUrl/admin/realms/$Realm/users/$($user.id)/federated-identity" -Headers $h
$googleLink = $federatedLinks | Where-Object { $_.identityProvider -eq "google" }

if (-not $googleLink) {
  throw "User exists but is NOT linked to Google IdP in realm '$Realm'. Login using 'Login with Google' (kc_idp_hint=google) and try again."
}

Write-Host "User is linked to Google IdP: provider=$($googleLink.identityProvider) googleUserId=$($googleLink.userId)"
Write-Host ""
Write-Host "Cannot read the stored Google access token via Admin REST API on this Keycloak version." -ForegroundColor Yellow
Write-Host "To verify whether Google returns the 'picture' claim, enable broker debug logs and inspect Keycloak logs during login." -ForegroundColor Yellow
Write-Host "Example:" -ForegroundColor Yellow
Write-Host "  cd infra" -ForegroundColor Yellow
Write-Host "  docker compose -f docker-compose.yml -f docker-compose.debug.yml up -d" -ForegroundColor Yellow
Write-Host "  docker logs --since=2m infra-keycloak-1 | Select-String -Pattern 'userinfo|picture|google|broker|oidc'" -ForegroundColor Yellow

param(
  [string]$KeycloakUrl = "http://localhost:8080",
  [string]$Realm = "quarkus-realm",
  [string]$AdminUser = "admin",
  [string]$AdminPassword = "admin",

  [string]$IdpAlias = "google",

  # You can pass these as args or env vars GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET
  [string]$GoogleClientId = $env:GOOGLE_CLIENT_ID,
  [string]$GoogleClientSecret = $env:GOOGLE_CLIENT_SECRET,

  # Default OIDC scopes requested from Google
  [string]$DefaultScope = "openid profile email",

  # Import Google 'picture' claim into a Keycloak user attribute
  [string]$PictureAttribute = "picture",
  [string]$PictureJsonField = "picture",
  [ValidateSet("IMPORT","FORCE","LEGACY")]
  [string]$SyncMode = "FORCE"
)

$ErrorActionPreference = "Stop"

function Get-AdminToken() {
  $token = Invoke-RestMethod -Method Post -Uri "$KeycloakUrl/realms/master/protocol/openid-connect/token" `
    -ContentType "application/x-www-form-urlencoded" `
    -Body @{ client_id = "admin-cli"; grant_type = "password"; username = $AdminUser; password = $AdminPassword }
  return $token.access_token
}

function Invoke-KcJson([string]$Method, [string]$Path, $Body = $null) {
  $token = Get-AdminToken
  $headers = @{ Authorization = "Bearer $token" }

  $uri = "$KeycloakUrl$Path"
  if ($null -eq $Body) {
    return Invoke-RestMethod -Method $Method -Uri $uri -Headers $headers
  }

  $json = $Body | ConvertTo-Json -Depth 12
  return Invoke-RestMethod -Method $Method -Uri $uri -Headers $headers -ContentType "application/json" -Body $json
}

function Try-InvokeKc([string]$Method, [string]$Path, $Body = $null) {
  try {
    return @{ ok = $true; value = (Invoke-KcJson -Method $Method -Path $Path -Body $Body) }
  } catch {
    return @{ ok = $false; error = $_ }
  }
}

if ([string]::IsNullOrWhiteSpace($GoogleClientId) -or [string]::IsNullOrWhiteSpace($GoogleClientSecret)) {
  throw "Missing Google client credentials. Provide -GoogleClientId/-GoogleClientSecret or set env vars GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET."
}

# 1) Ensure realm exists
$realmCheck = Try-InvokeKc -Method "GET" -Path "/admin/realms/$Realm"
if (-not $realmCheck.ok) {
  throw "Realm '$Realm' not found (or admin auth failed)."
}

Write-Host "Configuring Google IdP in realm '$Realm' on $KeycloakUrl ..."

# 2a) Ensure realm User Profile allows storing the picture attribute (strict mode)
try {
  $profile = Invoke-KcJson -Method "GET" -Path "/admin/realms/$Realm/users/profile"
  $hasPicture = $false
  if ($profile -and $profile.attributes) {
    $hasPicture = [bool]($profile.attributes | Where-Object { $_.name -eq $PictureAttribute } | Select-Object -First 1)
  }

  if (-not $hasPicture) {
    $picAttr = [ordered]@{
      name = $PictureAttribute
      displayName = $PictureAttribute
      group = "user-metadata"
      validations = @{ length = @{ max = 2048 } }
      permissions = @{ view = @("admin", "user"); edit = @("admin", "user") }
      multivalued = $false
    }

    if (-not $profile.attributes) {
      $profile | Add-Member -NotePropertyName attributes -NotePropertyValue @()
    }
    $profile.attributes += $picAttr

    Invoke-KcJson -Method "PUT" -Path "/admin/realms/$Realm/users/profile" -Body $profile | Out-Null
    Write-Host "- Updated realm User Profile to allow attribute '$PictureAttribute'"
  }
} catch {
  Write-Warning "Could not update User Profile (picture attribute). You can add it manually in Keycloak: Realm settings -> User profile. Details: $($_.Exception.Message)"
}

# 2) Create/update IdP instance
$idpGet = Try-InvokeKc -Method "GET" -Path "/admin/realms/$Realm/identity-provider/instances/$IdpAlias"

$idpRep = @{
  alias = $IdpAlias
  displayName = "Google"
  providerId = "google"
  enabled = $true
  trustEmail = $true
  storeToken = $true
  addReadTokenRoleOnCreate = $true
  linkOnly = $false
  firstBrokerLoginFlowAlias = "first broker login"
  config = @{
    clientId = $GoogleClientId
    clientSecret = $GoogleClientSecret
    defaultScope = $DefaultScope
    syncMode = $SyncMode
    disableUserInfo = "false"
    hideOnLoginPage = "false"
  }
}

if ($idpGet.ok) {
  Invoke-KcJson -Method "PUT" -Path "/admin/realms/$Realm/identity-provider/instances/$IdpAlias" -Body $idpRep | Out-Null
  Write-Host "- Updated IdP '$IdpAlias'"
} else {
  Invoke-KcJson -Method "POST" -Path "/admin/realms/$Realm/identity-provider/instances" -Body $idpRep | Out-Null
  Write-Host "- Created IdP '$IdpAlias'"
}

# 3) Ensure IdP mapper: import picture -> user attribute
$mappers = Invoke-KcJson -Method "GET" -Path "/admin/realms/$Realm/identity-provider/instances/$IdpAlias/mappers"
$existing = $mappers | Where-Object { $_.name -eq "avatar" } | Select-Object -First 1

$mapperRep = @{
  name = "avatar"
  identityProviderAlias = $IdpAlias
  identityProviderMapper = "oidc-user-attribute-idp-mapper"
  config = @{
    syncMode = $SyncMode
    # Keycloak expects `claim` for this mapper type; keep `jsonField` for backward compatibility.
    claim = $PictureJsonField
    jsonField = $PictureJsonField
    userAttribute = $PictureAttribute
    "user.attribute" = $PictureAttribute
  }
}

if ($null -ne $existing -and $existing.id) {
  $mapperRep.id = $existing.id
  Invoke-KcJson -Method "PUT" -Path "/admin/realms/$Realm/identity-provider/instances/$IdpAlias/mappers/$($existing.id)" -Body $mapperRep | Out-Null
  Write-Host "- Updated IdP mapper 'avatar' (picture -> $PictureAttribute)"
} else {
  Invoke-KcJson -Method "POST" -Path "/admin/realms/$Realm/identity-provider/instances/$IdpAlias/mappers" -Body $mapperRep | Out-Null
  Write-Host "- Created IdP mapper 'avatar' (picture -> $PictureAttribute)"
}

# 4) Ensure frontend client emits picture in UserInfo
$clients = Invoke-KcJson -Method "GET" -Path "/admin/realms/$Realm/clients?clientId=frontend"
$frontend = $clients | Select-Object -First 1
if ($null -eq $frontend -or -not $frontend.id) {
  throw "Client 'frontend' not found in realm '$Realm'."
}

$protoMappers = Invoke-KcJson -Method "GET" -Path "/admin/realms/$Realm/clients/$($frontend.id)/protocol-mappers/models"
$pictureMapper = $protoMappers | Where-Object { $_.protocolMapper -eq "oidc-usermodel-attribute-mapper" -and $_.config.'claim.name' -eq "picture" } | Select-Object -First 1

$pictureProtoMapper = @{
  name = "picture-userinfo"
  protocol = "openid-connect"
  protocolMapper = "oidc-usermodel-attribute-mapper"
  config = @{
    "user.attribute" = $PictureAttribute
    "claim.name" = "picture"
    "jsonType.label" = "String"
    "access.token.claim" = "false"
    "id.token.claim" = "false"
    "userinfo.token.claim" = "true"
    "multivalued" = "false"
  }
}

if ($null -ne $pictureMapper -and $pictureMapper.id) {
  $pictureProtoMapper.id = $pictureMapper.id
  Invoke-KcJson -Method "PUT" -Path "/admin/realms/$Realm/clients/$($frontend.id)/protocol-mappers/models/$($pictureMapper.id)" -Body $pictureProtoMapper | Out-Null
  Write-Host "- Updated client mapper 'picture-userinfo' for frontend"
} else {
  Invoke-KcJson -Method "POST" -Path "/admin/realms/$Realm/clients/$($frontend.id)/protocol-mappers/models" -Body $pictureProtoMapper | Out-Null
  Write-Host "- Created client mapper 'picture-userinfo' for frontend"
}

Write-Host "Done. Next: logout/login with Google and click 'Fetch UserInfo'."

function readConfig() {
  const urlParams = new URLSearchParams(window.location.search);
  const realmFromUrl = urlParams.get("realm");
  const realmFromStorage = window.localStorage.getItem("kc_realm");

  const keycloakUrlFromUrl = urlParams.get("keycloakUrl") || urlParams.get("kcUrl");
  const keycloakUrlFromStorage = window.localStorage.getItem("kc_url");

  const realm = realmFromUrl || realmFromStorage || "quarkus-realm";
  if (realmFromUrl) {
    window.localStorage.setItem("kc_realm", realmFromUrl);
  }

  const normalizeUrl = (value) => {
    if (!value) return value;
    return value.endsWith("/") ? value.slice(0, -1) : value;
  };

  const keycloakUrl =
    normalizeUrl(keycloakUrlFromUrl) ||
    normalizeUrl(keycloakUrlFromStorage) ||
    "http://localhost:8080";

  if (keycloakUrlFromUrl) {
    window.localStorage.setItem("kc_url", normalizeUrl(keycloakUrlFromUrl));
  }

  return { keycloakUrl, realm, clientId: "frontend" };
}

const { keycloakUrl, realm: keycloakRealm, clientId } = readConfig();

const keycloak = new Keycloak({
  url: keycloakUrl,
  realm: keycloakRealm,
  clientId,
});

const loginBtn = document.getElementById("loginBtn");
const googleLoginBtn = document.getElementById("googleLoginBtn");
const logoutBtn = document.getElementById("logoutBtn");
const refreshBtn = document.getElementById("refreshBtn");
const callBtn = document.getElementById("callBtn");
const failBtn = document.getElementById("failBtn");
const profileBtn = document.getElementById("profileBtn");
const createCheckBtn = document.getElementById("createCheckBtn");
const statusDot = document.getElementById("statusDot");
const statusText = document.getElementById("statusText");
const tokenEl = document.getElementById("token");
const resultEl = document.getElementById("result");
const avatarEl = document.getElementById("avatar");
const displayNameEl = document.getElementById("displayName");
const displaySubEl = document.getElementById("displaySub");
const userinfoBtn = document.getElementById("userinfoBtn");
const originEl = document.getElementById("origin");

const USERINFO_URL = `${keycloakUrl}/realms/${encodeURIComponent(keycloakRealm)}/protocol/openid-connect/userinfo`;
const OIDC_SCOPE = "openid profile email";

function setAuthenticated(isAuth) {
  loginBtn.disabled = isAuth;
  googleLoginBtn.disabled = isAuth;
  logoutBtn.disabled = !isAuth;
  refreshBtn.disabled = !isAuth;
  callBtn.disabled = !isAuth;
  failBtn.disabled = !isAuth;
  profileBtn.disabled = !isAuth;
  createCheckBtn.disabled = !isAuth;
  userinfoBtn.disabled = !isAuth;
  statusDot.className = `dot ${isAuth ? "online" : "offline"}`;
  statusText.textContent = isAuth ? "Authenticated" : "Not authenticated";
}

function setUserFromClaims(claims) {
  if (!claims) {
    displayNameEl.textContent = "-";
    displaySubEl.textContent = "-";
    avatarEl.removeAttribute("src");
    return;
  }

  const name =
    claims.name ||
    claims.preferred_username ||
    claims.given_name ||
    claims.email ||
    "-";
  displayNameEl.textContent = name;

  const sub = claims.sub || "-";
  displaySubEl.textContent = `sub: ${sub}`;

  const picture = claims.picture;
  if (typeof picture === "string" && picture.startsWith("http")) {
    avatarEl.src = picture;
  } else {
    avatarEl.removeAttribute("src");
  }
}

function showToken() {
  if (!keycloak.token) {
    tokenEl.textContent = "-";
    setUserFromClaims(null);
    return;
  }

  const exp = keycloak.tokenParsed?.exp
    ? new Date(keycloak.tokenParsed.exp * 1000).toLocaleTimeString()
    : "-";
  const iat = keycloak.tokenParsed?.iat
    ? new Date(keycloak.tokenParsed.iat * 1000).toLocaleTimeString()
    : "-";
  const jti = keycloak.tokenParsed?.jti || "-";
  tokenEl.textContent = `${keycloak.token}\n\nToken iat: ${iat}\nToken exp: ${exp}\nToken jti: ${jti}`;

  // If Keycloak is configured to emit it, picture may already be in the token.
  setUserFromClaims(keycloak.tokenParsed || null);
}

async function fetchUserInfo() {
  await keycloak.updateToken(30);
  const response = await fetch(USERINFO_URL, {
    headers: {
      Authorization: `Bearer ${keycloak.token}`,
    },
  });

  const text = await response.text();
  if (!response.ok) {
    throw new Error(`${response.status} ${response.statusText}: ${text}`);
  }

  try {
    return JSON.parse(text);
  } catch {
    throw new Error(`UserInfo was not JSON: ${text}`);
  }
}

async function init() {
  try {
    if (originEl) {
      originEl.textContent = `${window.location.origin} (kc=${keycloakUrl}, realm=${keycloakRealm})`;
    }

    keycloak.onAuthError = (errorData) => {
      resultEl.textContent = `Auth error: ${JSON.stringify(errorData)}`;
    };
    keycloak.onAuthRefreshError = () => {
      resultEl.textContent = "Auth refresh error (token refresh failed).";
    };
    keycloak.onTokenExpired = () => {
      resultEl.textContent = "Token expired. Click Refresh Token or Login.";
    };
    keycloak.onReady = (authenticated) => {
      // Helps diagnose "login button does nothing" situations.
      resultEl.textContent = authenticated
        ? "Keycloak ready: authenticated"
        : "Keycloak ready: not authenticated";
    };

    const authenticated = await keycloak.init({
      onLoad: "check-sso",
      pkceMethod: "S256",
      scope: OIDC_SCOPE,
      silentCheckSsoRedirectUri: window.location.origin + "/silent-check-sso.html",
    });

    setAuthenticated(authenticated);
    showToken();

    // Try to hydrate UI data (like picture) even if not present in the token.
    if (authenticated) {
      try {
        const info = await fetchUserInfo();
        setUserFromClaims(info);
      } catch (err) {
        // Keep the app usable even if userinfo doesn't include picture.
        console.warn("UserInfo fetch failed", err);
      }
    }
  } catch (err) {
    const origin = window.location.origin;
    resultEl.textContent =
      `Init error: ${err}\n` +
      `Origin: ${origin}\n` +
      "Common cause: Keycloak client 'frontend' is missing this origin in Redirect URIs/Web Origins.";
  }
}

loginBtn.addEventListener("click", () => keycloak.login({ scope: OIDC_SCOPE }));
googleLoginBtn.addEventListener("click", () =>
  keycloak.login({
    scope: OIDC_SCOPE,
    idpHint: "google",
    // Force a fresh broker round-trip so IdP mappers (like picture import) are executed.
    prompt: "login",
  })
);
logoutBtn.addEventListener("click", () => keycloak.logout());
userinfoBtn.addEventListener("click", async () => {
  try {
    const info = await fetchUserInfo();
    setUserFromClaims(info);
    resultEl.textContent = `200 OK\n${JSON.stringify(info, null, 2)}`;
  } catch (err) {
    resultEl.textContent = `UserInfo error: ${err}`;
  }
});
refreshBtn.addEventListener("click", async () => {
  try {
    const refreshed = await keycloak.updateToken(9999);
    showToken();
    const exp = keycloak.tokenParsed?.exp
      ? new Date(keycloak.tokenParsed.exp * 1000).toLocaleTimeString()
      : "-";
    resultEl.textContent = refreshed
      ? `Token refreshed. New exp: ${exp}`
      : `Token still valid (>30s). Current exp: ${exp}`;
  } catch (err) {
    resultEl.textContent = `Refresh error: ${err}`;
  }
});

callBtn.addEventListener("click", async () => {
  try {
    await keycloak.updateToken(30);
    const response = await fetch("http://localhost:8081/orders/pay", {
      headers: {
        Authorization: `Bearer ${keycloak.token}`,
      },
    });

    const text = await response.text();
    resultEl.textContent = `${response.status} ${response.statusText}\n${text}`;
  } catch (err) {
    resultEl.textContent = `Call error: ${err}`;
  }
});

failBtn.addEventListener("click", async () => {
  try {
    await keycloak.updateToken(30);
    const response = await fetch("http://localhost:8081/orders/pay-fail", {
      headers: {
        Authorization: `Bearer ${keycloak.token}`,
      },
    });

    const text = await response.text();
    resultEl.textContent = `${response.status} ${response.statusText}\n${text}`;
  } catch (err) {
    resultEl.textContent = `Call error: ${err}`;
  }
});

profileBtn.addEventListener("click", async () => {
  try {
    await keycloak.updateToken(30);
    const response = await fetch("http://localhost:8081/orders/profile", {
      headers: {
        Authorization: `Bearer ${keycloak.token}`,
      },
    });

    const text = await response.text();
    try {
      const json = JSON.parse(text);
      resultEl.textContent = `${response.status} ${response.statusText}\n${JSON.stringify(json, null, 2)}`;
    } catch {
      resultEl.textContent = `${response.status} ${response.statusText}\n${text}`;
    }
  } catch (err) {
    resultEl.textContent = `Call error: ${err}`;
  }
});

createCheckBtn.addEventListener("click", async () => {
  try {
    await keycloak.updateToken(30);
    const amount = 250;
    const response = await fetch(
      `http://localhost:8081/orders/create-check?amount=${amount}`,
      {
        headers: {
          Authorization: `Bearer ${keycloak.token}`,
        },
      }
    );

    const text = await response.text();
    resultEl.textContent = `${response.status} ${response.statusText}\n${text}`;
  } catch (err) {
    resultEl.textContent = `Call error: ${err}`;
  }
});

init();

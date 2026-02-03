const keycloak = new Keycloak({
  url: "http://localhost:8080",
  realm: "quarkus-realm",
  clientId: "frontend",
});

const loginBtn = document.getElementById("loginBtn");
const logoutBtn = document.getElementById("logoutBtn");
const refreshBtn = document.getElementById("refreshBtn");
const callBtn = document.getElementById("callBtn");
const statusDot = document.getElementById("statusDot");
const statusText = document.getElementById("statusText");
const tokenEl = document.getElementById("token");
const resultEl = document.getElementById("result");

function setAuthenticated(isAuth) {
  loginBtn.disabled = isAuth;
  logoutBtn.disabled = !isAuth;
  refreshBtn.disabled = !isAuth;
  callBtn.disabled = !isAuth;
  statusDot.className = `dot ${isAuth ? "online" : "offline"}`;
  statusText.textContent = isAuth ? "Authenticated" : "Not authenticated";
}

function showToken() {
  if (!keycloak.token) {
    tokenEl.textContent = "-";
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
}

async function init() {
  try {
    const authenticated = await keycloak.init({
      onLoad: "check-sso",
      pkceMethod: "S256",
      silentCheckSsoRedirectUri: window.location.origin + "/silent-check-sso.html",
    });

    setAuthenticated(authenticated);
    showToken();
  } catch (err) {
    resultEl.textContent = `Init error: ${err}`;
  }
}

loginBtn.addEventListener("click", () => keycloak.login());
logoutBtn.addEventListener("click", () => keycloak.logout());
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

init();

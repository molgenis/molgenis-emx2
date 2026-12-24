// "" at the root, "/a/b" under a path. EMX2 sets it in the page it serves.
const base = window.MOLGENIS_BASE_PATH ?? "";

const response = await fetch(`${base}/api/graphql`, {
  method: "POST",
  headers: { "Content-Type": "application/json" },
  body: JSON.stringify({ query: "{ _session { email } }" }),
});
document.getElementById("user").textContent = (
  await response.json()
).data._session.email;

// A history router uses the same base: strip it from the location to get the route.
const appRoot = `${base}/apps/example-app`;
const showRoute = () =>
  (document.getElementById("route").textContent =
    location.pathname.slice(appRoot.length) || "/");
const go = (route) => {
  history.pushState({}, "", appRoot + route);
  showRoute();
};
document.getElementById("home").onclick = () => go("");
document.getElementById("about").onclick = () => go("/about");
addEventListener("popstate", showRoute);
showRoute();

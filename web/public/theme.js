// Light or dark, for the plan page, /potluck and /order. Loaded in <head> without
// defer so the mode is set before anything paints.
// The first visit follows the device; a tap on the sun or moon is remembered.
(function () {
  var KEY = "tablewhere.theme";
  var root = document.documentElement;
  var device = window.matchMedia("(prefers-color-scheme: light)");
  var chosen = null;
  try { chosen = localStorage.getItem(KEY); } catch (e) { /* storage blocked: this visit only */ }

  function apply() {
    var theme = chosen === "light" || chosen === "dark" ? chosen : device.matches ? "light" : "dark";
    var changed = root.dataset.theme !== theme;
    root.dataset.theme = theme;
    var meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.content = theme === "light" ? "#F7F4EE" : "#0B0B0F";
    var button = document.getElementById("theme-toggle");
    if (button) button.setAttribute("aria-label", theme === "light" ? "Switch to dark mode" : "Switch to light mode");
    if (changed) window.dispatchEvent(new Event("themechange"));   // app.js recolors its maps
  }

  apply();
  if (device.addEventListener) device.addEventListener("change", apply);
  // Another tab of ours changed it.
  window.addEventListener("storage", function (e) { if (e.key === KEY) { chosen = e.newValue; apply(); } });
  document.addEventListener("DOMContentLoaded", function () {
    apply();
    var button = document.getElementById("theme-toggle");
    if (button) button.addEventListener("click", function () {
      chosen = root.dataset.theme === "light" ? "dark" : "light";
      try { localStorage.setItem(KEY, chosen); } catch (e) { /* this visit only */ }
      apply();
    });
  });
})();

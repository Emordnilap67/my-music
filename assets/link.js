"use strict";
/* The background link and away from home. Link.java keeps the line open, Away.java goes
   through home's internet address. This file draws their two rows at the bottom of the Play on sheet, and the box for the
   home address. */
let LK = {};
const drawDevsLink = drawDevs;
drawDevs = function () {
  drawDevsLink();
  try { LK = JSON.parse(N.lkInfo()); } catch (e) { LK = {}; }
  const other = LK.me === "Tablet" ? "phone" : "tablet";
  const pair = LK.paired && LK.paired.length ? "paired with the " + LK.paired.join(" and ").toLowerCase()
    : "not paired yet - open the app on both at home";
  let h = '<button class="srow sortrow" data-bg aria-checked="' + !!LK.bg + '"><span>Stay linked in the background<small>' +
    (LK.bg ? "On - a song started on the " + other + " shows here at once, app open or not" : "Off - only while the app is open") +
    '</small></span></button>';
  h += '<button class="srow" data-away><span>Away from home<small>' +
    (LK.home ? "Home " + esc(LK.home) + " · " + pair : "Not set up - tap to type your home's internet address") +
    '</small></span></button>';
  $("#dList").insertAdjacentHTML("beforeend", h);
};
document.body.insertAdjacentHTML("beforeend",
  '<div id="awsheet" class="sheet hidden" role="dialog" aria-modal="true" aria-labelledby="awTitle"><div class="sheetcard">' +
  '<b id="awTitle">Away from home</b><span id="awSub"></span>' +
  '<input id="awHome" class="search" type="text" autocomplete="off" spellcheck="false" maxlength="100" aria-label="Home address">' +
  '<button id="awGo" class="pill main wide">Save</button><button id="awCancel" class="srow">Cancel</button></div></div>');
const closeAway = () => { $("#awsheet").classList.add("hidden"); $("#awHome").blur(); };
$("#awCancel").onclick = closeAway;
$("#awsheet").addEventListener("click", e => { if (e.target.id === "awsheet") closeAway(); });
$("#awHome").addEventListener("keydown", e => { if (e.key === "Enter") { e.preventDefault(); $("#awGo").click(); } });
$("#awGo").onclick = () => {
  const v = $("#awHome").value.trim();
  if (v && !/^[A-Za-z0-9.:\-]{1,100}$/.test(v)) { toast("Only numbers, letters, dots and dashes"); return; }
  N.lkSetHome(v); closeAway();
  toast(v ? "Saved - the other device gets it when they meet at home" : "Away from home is off");
  drawDevs();
};
$("#dsheet").addEventListener("click", e => {
  if (e.target.closest("[data-bg]")) { LK.bg = !LK.bg; N.lkSetBg(LK.bg); drawDevs(); return; }
  if (!e.target.closest("[data-away]")) return;
  const me = LK.me === "Tablet" ? "tablet" : "phone";
  $("#awSub").textContent = "In your router's app or settings, keep this " + me + "'s address (" + (LK.ip || "on the Wi-Fi") +
    ") and forward port " + (LK.out || "") + " to it. Then type home's internet address here - once, on either device.";
  $("#awHome").value = LK.home || "";
  $("#awsheet").classList.remove("hidden");
  setTimeout(() => $("#awHome").focus(), 80);
});

"use strict";
/* New songs copy by themselves when the phone and the tablet meet. NewSongs.java does the
   copying; this file draws its line and its switch at the bottom of the Play on sheet, and tells it to look. */
let NS = { auto: true, copy: "" };
window.onNewSongs = j => { if (j) NS = j; if (!$("#dsheet").classList.contains("hidden")) drawDevs(); };
const drawDevsBefore = drawDevs;
drawDevs = function () {
  drawDevsBefore();
  try { NS = JSON.parse(N.cxAuto()); } catch (e) {}
  let h = NS.copy ? '<div class="dnote">' + esc(NS.copy) + '...</div>' : "";
  h += '<button class="srow sortrow" data-auto aria-checked="' + NS.auto + '"><span>Copy new songs by themselves<small>' +
    (NS.auto ? "On - a song new on the other device comes here when the two meet" : "Off - only when you tap Take its songs") +
    '</small></span></button>';
  $("#dList").insertAdjacentHTML("beforeend", h);
};
$("#dsheet").addEventListener("click", e => {
  if (!e.target.closest("[data-auto]")) return;
  NS.auto = !NS.auto; N.cxSetAuto(NS.auto); drawDevs();
});
const onConnectBefore = window.onConnect;
window.onConnect = j => { onConnectBefore(j); if (N && N.cxLook) N.cxLook(); };
document.addEventListener("visibilitychange", () => { if (!document.hidden && N && N.cxLook) N.cxLook(); });
if (N && N.cxLook) N.cxLook();

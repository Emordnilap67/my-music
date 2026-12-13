"use strict";
/* Pairing (Pair.java): only devices paired once see each other. This file adds "Pair a device" to the Play on sheet and
   draws the pairing sheet - the devices found with their codes; tap the code that shows on both. */
let PR = { open: false, left: 0, found: [], paired: [] }, prTick = 0, prScan = 0, prSure = false;
const drawDevsPair = drawDevs;
drawDevs = function () {
  drawDevsPair();
  try { PR = JSON.parse(N.prState()); } catch (e) {}
  const names = (PR.paired || []).map(p => p.name).filter(Boolean);
  $("#dList").insertAdjacentHTML("beforeend", '<button class="srow" data-pair><span>Pair a device<small>' +
    (names.length ? "Paired with " + esc(names.join(", ")) : "Only paired devices see each other - pair your devices once") +
    '</small></span></button>');
};
document.body.insertAdjacentHTML("beforeend",
  '<div id="prsheet" class="sheet hidden" role="dialog" aria-modal="true" aria-labelledby="prTitle"><div class="sheetcard">' +
  '<b id="prTitle">Pair a device</b><span>Open Pair a device on the other device too (same Wi-Fi). When the same code shows on both, tap it on both.</span>' +
  '<div id="prList"></div><button id="prReset" class="srow"><span>Unpair everything<small>Every device paired with this one has to pair again</small></span></button>' +
  '<button id="prCancel" class="srow">Close</button></div></div>');
function prDraw() {
  try { PR = JSON.parse(N.prState()); } catch (e) { return; }
  let h = "";
  (PR.found || []).forEach(d => {
    const what = d.done ? "Paired - it's in Play on now" : d.mine && !d.theirs ? "Tapped here - now tap the same code on the other one"
      : d.theirs && !d.mine ? "Tapped there - tap it here too" : "The same code on the other one? Tap it";
    h += '<button class="srow" data-prsame="' + esc(d.id) + '"><span><b style="font-size:1.3em;letter-spacing:.08em">' + esc(d.code) +
      '</b> ' + esc(d.label || d.name) + '<small>' + (d.label ? esc(d.name) + " · " : "") + what + '</small></span></button>';
  });
  if (PR.open) {
    const m = Math.floor(PR.left / 60), s = String(PR.left % 60).padStart(2, "0");
    if (!(PR.found || []).length) h += '<div class="dnote">Looking on your Wi-Fi... open for ' + m + ':' + s + '</div>';
  } else {
    h += '<div class="dnote">Closed. Open it again to pair.</div><button class="srow" id="prAgain">Open it again</button>';
  }
  $("#prList").innerHTML = h;
}
function openPair() {
  if (!N || !N.prOpen) return;
  $("#dsheet").classList.add("hidden");
  prSure = false; $("#prReset").querySelector("span").firstChild.textContent = "Unpair everything";
  N.prOpen(); prDraw(); $("#prsheet").classList.remove("hidden");
  clearInterval(prTick); clearInterval(prScan);
  prTick = setInterval(prDraw, 700);
  prScan = setInterval(() => { if (PR.open) N.cxScan(); }, 7000);
}
function closePair() {
  clearInterval(prTick); clearInterval(prScan);
  $("#prsheet").classList.add("hidden");
  if (N && N.prClose) N.prClose();
}
$("#prCancel").onclick = closePair;
$("#prsheet").addEventListener("click", e => {
  if (e.target.id === "prsheet") { closePair(); return; }
  if (e.target.closest("#prAgain")) { openPair(); return; }
  if (e.target.closest("#prReset")) {
    if (!prSure) { prSure = true; $("#prReset").querySelector("span").firstChild.textContent = "Tap again to unpair everything"; return; }
    N.prReset(); closePair(); toast("Unpaired - pair your devices again to link them"); return;
  }
  const b = e.target.closest("[data-prsame]");
  if (b) { N.prSame(b.dataset.prsame); setTimeout(prDraw, 300); }
});
$("#dsheet").addEventListener("click", e => { if (e.target.closest("[data-pair]")) openPair(); });

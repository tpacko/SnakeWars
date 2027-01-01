// The page every player sees, both in a browser and inside the Android app. It only draws what the
// host sends and reports which way this player is turning; the host decides everything else.
// A TV opens it as /?tv: it shows the game to the whole room, but nobody plays on it.

import * as board from "./board.js";
import { snakes } from "./board.js";
import { COUNT as KIND_COUNT, icon, isBad, kindsOff, nameOf as nameOfKind, onKindsChange, updateKinds } from "./powerups.js";
import * as replay from "./replay.js";
import { element, hideStandings, loadRecords, metres, readyMark, setResults, showResults, showStandings, snakeMark } from "./results.js";
import { isMuted, play, setMuted, wake } from "./sound.js";
import { openWheel, ownerOf, setUpWheel, updateWheel } from "./wheel.js";

const $ = (id) => document.getElementById(id);
const all = (selector) => document.querySelectorAll(selector);
const params = new URLSearchParams(location.search);
const hostKey = params.get("host");
const inApp = params.has("app"); // The app is already fullscreen and landscape.
const onTv = params.has("tv");
const touch = matchMedia("(pointer: coarse)").matches;
const COLOR_NAMES = ["Yellow", "Red", "Blue", "White", "Pink", "Green", "Purple", "Orange"];
const HUD_HEIGHT = 48;

let myId = 0;
let isHost = false;
let state = null;
let joined = false;
let palette = []; // The colours the host gives out.
let picked = false; // Whether this player has chosen a colour since the page was opened.

const player = (id) => state?.players.find((p) => p.id === id);
const nameOf = (id) => player(id)?.name ?? "";
const hostName = () => state.players.find((p) => p.host)?.name ?? "the host";
const screenName = () => document.body.dataset.screen;

// ---------------------------------------------------------------- connection

let socket = null;
let retryTimer = 0;
let lastHeard = 0;

// Kept per tab, so two tabs on one PC are two players. (crypto.randomUUID needs https, which a phone can't offer.)
const token = sessionStorage.token ||= Array.from(crypto.getRandomValues(new Uint8Array(12)), (b) => b.toString(16).padStart(2, "0")).join("");

function connect() {
  clearTimeout(retryTimer);
  const ws = new WebSocket("ws://" + location.host + "/ws");
  socket = ws;
  ws.onopen = () => {
    if (onTv) return ws.send(JSON.stringify({ t: "watch" }));
    ws.send(JSON.stringify({ t: "join", token, name: $("name").value, color: localStorage.color, ...(hostKey && { host: hostKey }) }));
    lastTurn = 0;
    sendTurn();
  };
  ws.onmessage = (event) => {
    if (socket !== ws) return;
    lastHeard = performance.now();
    receive(JSON.parse(event.data));
  };
  ws.onclose = () => {
    if (socket !== ws) return;
    socket = null;
    if (!joined) return;
    $("offline").hidden = false;
    retryTimer = setTimeout(connect, 1000);
  };
}

function send(message) {
  if (!onTv && socket?.readyState === WebSocket.OPEN) socket.send(JSON.stringify(message));
}

function reconnectNow() {
  if (!joined) return;
  const old = socket;
  socket = null;
  old?.close();
  connect();
}

// A phone that was asleep, or a Wi-Fi that vanished, may never report that the link is gone.
document.addEventListener("visibilitychange", () => {
  if (!document.hidden && (!socket || socket.readyState > WebSocket.OPEN)) reconnectNow();
});
setInterval(() => {
  const running = state && !state.paused && (state.phase === "countdown" || state.phase === "playing");
  if (running && socket?.readyState === WebSocket.OPEN && performance.now() - lastHeard > 3000) reconnectNow();
}, 1000);

function receive(message) {
  switch (message.t) {
    case "welcome":
      myId = message.id;
      isHost = message.host;
      board.setArena(message);
      palette = message.colors;
      setUpWheel(message.colorDistance, pickColor);
      joined = true;
      sessionStorage.joined = "1";
      $("offline").hidden = true;
      if (isHost && localStorage.settings) send({ t: "settings", ...JSON.parse(localStorage.settings) });
      break;
    case "full":
      joined = false;
      delete sessionStorage.joined;
      $("offline").hidden = true;
      $("join-note").textContent = "This game already has 5 players. Try again when someone leaves.";
      state = null;
      forgetReplays();
      show("join");
      break;
    case "state": update(message); break;
    case "round": board.beginRound(message.snakes, message.new, message.items); break;
    case "item": board.addItem(message.i); break;
    case "pick": showPick(message); break;
    case "erase": showErasure(message); break;
    case "f": for (const [id, x, y, pen] of message.s) board.advance(id, x, y, pen); break;
    case "crash": showCrashes(message.s); break;
    case "results": setResults(message.players); break;
  }
}

// ---------------------------------------------------------------- joining

$("name").value = params.get("name") ?? localStorage.name ?? "";
for (const text of all("[data-steering]")) {
  text.textContent = touch ? "Hold the left or right side of the screen to turn." : "Hold the left or right arrow key to turn.";
}
if (touch) document.body.dataset.touch = "";
if (onTv) {
  document.body.dataset.tv = "";
  $("lobby").prepend(document.querySelector(".wordmark"));
}

function join() {
  joined = true;
  connect();
}

$("join-form").addEventListener("submit", (event) => {
  event.preventDefault();
  localStorage.name = $("name").value;
  $("join-note").textContent = "";
  $("name").blur();
  goFullscreen();
  join();
});

// Phones only: there the browser's bars take a good part of the screen.
const canFullscreen = touch && !inApp && document.fullscreenEnabled;
const installed = matchMedia("(display-mode: standalone)").matches || navigator.standalone;
$("howto-fullscreen").hidden = !(touch && !inApp && !canFullscreen && !installed);

function goFullscreen() {
  if (!canFullscreen || document.fullscreenElement) return;
  document.documentElement.requestFullscreen({ navigationUI: "hide" })
    .then(() => screen.orientation?.lock?.("landscape"))
    .catch(() => {}); // Playable without it, and the next tap tries again.
}
addEventListener("pointerup", () => { if (joined) goFullscreen(); });

// ---------------------------------------------------------------- following the game

function show(name) {
  if (screenName() === name) return;
  document.body.dataset.screen = name;
  if (name === "game") layout();
}

let scoresBefore = new Map();

function update(next) {
  const before = state;
  state = next;
  isHost = !!player(myId)?.host; // On a TV, someone else takes over when the host leaves.
  board.update(state, myId);
  updateWheel(state.players, myId);
  if (picked && player(myId)) localStorage.color = player(myId).color;
  drawLobby();
  drawReady();
  drawScores(before);
  drawCaption();
  $("paused").hidden = !(state.paused && isHost && !state.tvAway);
  $("hints").hidden = !(state.phase === "countdown" && state.round === 1 && !state.paused && state.players.some((p) => p.id === myId && p.alive));

  const started = state.phase === "countdown" && before?.phase !== "countdown" && before?.phase !== "playing";
  if (started) {
    scoresBefore = new Map(state.players.map((p) => [p.id, p.score]));
    for (const dialog of all("dialog[open]")) dialog.close(); // Nobody should miss the start while reading.
  }
  if (state.phase !== "roundOver" || state.paused) {
    hideStandings();
    $("between").hidden = true;
  }
  const over = state.phase === "roundOver" || state.phase === "matchOver";
  const justEnded = before?.phase === "playing" && over;
  if (!over && state.phase !== "playing") forgetReplays();
  if (justEnded) watchTheEnd(crashes.last);
  else if (crashes.mine) watch(crashes.mine);
  crashes = {};

  switch (state.phase) {
    case "lobby":
      board.clear();
      show("lobby");
      break;
    case "matchOver":
      if (!ending) finish();
      break;
    case "roundOver":
      show("game");
      if (!ending && !state.paused) askWhoIsReady();
      break;
    default:
      show("game");
  }
  makeSounds(before, justEnded);
}

// ---------------------------------------------------------------- replays

const LOOK_MS = 900; // Time to see a crash as it happens.
const WINNER_MS = 1300;
const wait = (ms) => new Promise((done) => setTimeout(done, ms));

let crashes = {}; // What was just heard: { mine, last }, as in replay.show().
let shown = Promise.resolve(); // One replay at a time.
let scene = 0; // Goes up when a round is history, so that nothing from it shows up late.
let ending = false; // From the crash that ended the round until this player has seen it again.
$("replay-note").querySelector("span").textContent = onTv ? "" : touch ? "Tap to skip" : "Space to skip";

function watch(crash) {
  const now = scene;
  shown = shown.then(() => wait(LOOK_MS)).then(() => { if (crash && now === scene) return replay.show(crash); });
  return shown;
}

/** Everyone sees the crash that decided the round. Only then come the scores. */
async function watchTheEnd(crash) {
  const now = scene;
  ending = true;
  await watch(crash);
  if (state?.phase === "matchOver") await wait(WINNER_MS);
  if (now !== scene) return;
  ending = false;
  if (state.phase === "matchOver") finish();
  else if (!state.paused) askWhoIsReady();
}

function forgetReplays() {
  scene++;
  ending = false;
  shown = Promise.resolve();
  replay.stop(true);
}

// ---------------------------------------------------------------- between rounds

/** The board stays until everyone has tapped the screen. */
function askWhoIsReady() {
  if (state.target) showStandings(state, scoresBefore);
  const others = state.players.filter((p) => p.online && !p.ready && p.id !== myId).map((p) => p.name);
  const ready = onTv || player(myId)?.ready;
  const ask = (touch ? "Tap the screen" : "Click or press Space") + (state.target ? " when you're ready" : " to go again");
  $("ready-note").textContent = !ready ? ask : others.length ? "Waiting for " + others.join(", ").replace(/, ([^,]*)$/, " and $1") : "";
  $("go-on").hidden = !(isHost && ready && others.length);
  $("between").hidden = !$("ready-note").textContent;
}

function readyForNextRound() {
  if (state?.phase !== "roundOver" || state.paused || ending || onTv || player(myId)?.ready) return;
  play("tap");
  send({ t: "ready", on: true });
}

function makeSounds(before, justEnded) {
  if (state.paused) return;
  if (state.phase === "countdown" && (before?.phase !== "countdown" || before.count !== state.count || before.paused)) play("count");
  if (state.phase === "playing" && before?.phase === "countdown") play("go");
  if (!justEnded || !state.target) return;
  if (state.phase === "matchOver" && (onTv || state.winner === myId)) play("match");
  else if (onTv || player(myId)?.alive) play("round");
}

function finish() {
  if (screenName() !== "results") {
    show("results");
    showResults(state, myId);
  }
  $("again").hidden = !isHost;
  $("results").querySelector("[data-stop]").hidden = !isHost;
  $("results-note").textContent = state.tvAway ? TV_AWAY : isHost ? readiness() : "Waiting for " + hostName() + " to start again";
}

/** Seen by one of the players, or by nobody in particular. */
function describeCrash([id, cause, by], viewer) {
  const who = id === viewer ? "You" : nameOf(id);
  return {
    left: who + " left",
    wall: who + " hit the wall",
    own: who + " hit " + (id === viewer ? "your" : "their") + " own line",
    line: who + " hit " + (by === viewer ? "your" : nameOf(by) + "'s") + " line",
    head: who + " and " + (by === viewer ? "you" : nameOf(by)) + " collided",
  }[cause];
}

function showCrashes(list) {
  const out = new Set(list.map(([id]) => id));
  let pairs = 0;
  // There is nothing to see when someone leaves.
  const visible = list.filter(([, cause]) => cause !== "left").map((crash) => {
    const [id, , by] = crash;
    return { id, by, tick: board.ticksOf(snakes.get(id)), text: describeCrash(crash, myId) };
  });
  const mine = visible.find(({ id }) => id === myId);
  crashes = { mine, last: mine ?? visible[0] };
  for (const crash of list) {
    const [id, cause, by] = crash;
    let text = describeCrash(crash);
    if (cause === "head" && out.has(by) && pairs++ % 2) text = ""; // Both are in the list, but it was one crash.
    board.crash(id, text);
  }
  if (onTv) play("crash");
  else if (out.has(myId)) {
    play("crash");
    navigator.vibrate?.(80);
  } else if (player(myId)?.alive && state.target) {
    board.cheer("+" + list.length);
    play("point");
  } else play("tap");
}

/** A mystery is shown as what it turned out to be, which may be meant for others and still hit whoever opened it. */
function showPick({ by, item, kind, target }) {
  board.takeItem(item);
  if (onTv) play("pick");
  if (!player(myId)?.alive) return;
  const name = nameOfKind(kind);
  const mine = by === myId;
  if (target === "everyone") board.cheer(name);
  else if (mine && target === "others") board.cheer("Others: " + name.toLowerCase());
  else if (mine !== (target === "others")) board.cheer(name);
  else return;
  if (target !== "everyone") play(mine && !(target === "self" && isBad(kind)) ? "pick" : "hit");
}

function showErasure({ by, x, y, r }) {
  board.erase(x, y, r);
  if (board.isWholeBoard(r)) play("wipe");
  else if (onTv || by === myId) play("blast");
}

// ---------------------------------------------------------------- lobby

const TV_AWAY = "Open SnakeWars on the TV again to go on.";
let lobbyShown = "";
let lobbyIds = new Set();

function drawLobby() {
  $("settings").hidden = $("start").hidden = !isHost;
  for (const input of all("#settings [type=radio]")) input.checked = state[input.name] === input.value;
  updateKinds(state.off, isHost);
  const kinds = KIND_COUNT - state.off.length;
  $("kinds").textContent = kinds === KIND_COUNT ? "Power-ups" : (kinds || "No") + (kinds === 1 ? " power-up" : " power-ups");
  const online = state.players.filter((p) => p.online).length;
  $("start").textContent = online > 1 ? "Start match" : "Practise alone";
  const goal = state.target ? "First to " + state.target + " points wins. " : "";
  const pace = { slow: "Slow game. ", normal: "", fast: "Fast game. " }[state.speed];
  $("lobby-note").textContent = state.tvAway ? TV_AWAY : isHost ? goal + readiness() : online ? pace + goal + "Waiting for " + hostName() + " to start." : "";

  // Only redrawn when it has changed, so that a colour can be picked with the keyboard.
  const now = JSON.stringify([isHost, state.players.map((p) => [p.id, p.name, p.color, p.ready, p.bot])]);
  if (now === lobbyShown) return;
  lobbyShown = now;
  const rows = state.players.map((p) => {
    const row = element("li", p.bot ? "bot" : "");
    row.append(snakeMark(p.color, lobbyIds.has(p.id) ? "" : "new"), element("span", "name", p.name));
    const tag = p.id === myId ? "you" : p.host ? "host" : "";
    if (tag) row.append(element("span", "tag", tag));
    if (p.bot) row.append(element("span", "tag", isHost ? "AI" : LEVELS[p.bot] + " AI"));
    else if (!p.host) row.append(readyMark(p.ready));
    if (p.bot && isHost) row.append(...botButtons(p));
    if (p.id === myId) row.append(colorPicker(p.color));
    return row;
  });
  if (rows.length < 5) {
    const row = element("li", "empty");
    const waiting = !isHost && ["Waiting for players", "Waiting for others to join"][rows.length];
    row.append(snakeMark(0), element("span", "name", waiting || "Room for " + (5 - rows.length) + " more"));
    if (isHost) row.append(lobbyButton("add", "Add AI", "Add an AI player", () => send({ t: "addBot", level: localStorage.botLevel || "normal" })));
    rows.push(row);
  }
  const { color, key } = document.activeElement?.dataset ?? {};
  $("lobby-players").replaceChildren(...rows);
  if (color) $("lobby-players").querySelector("[aria-pressed=true]")?.focus();
  if (key) $("lobby-players").querySelector(`[data-key="${key}"]`)?.focus();
  lobbyIds = new Set(state.players.map((p) => p.id));
}

const LEVELS = { easy: "Easy", normal: "Normal", hard: "Hard", brutal: "Brutal" };

function lobbyButton(key, text, label, onClick) {
  const button = element("button", "small", text);
  button.dataset.key = key;
  if (label) button.setAttribute("aria-label", label);
  button.addEventListener("click", onClick);
  return button;
}

/** For the host: how well an AI player plays, and a way to get rid of it. */
function botButtons({ id, name, bot }) {
  const names = Object.keys(LEVELS);
  const next = names[(names.indexOf(bot) + 1) % names.length];
  const level = lobbyButton("level" + id, LEVELS[bot], name + " plays at level " + LEVELS[bot] + ". Change to " + LEVELS[next], () => {
    localStorage.botLevel = next; // For the next one too.
    send({ t: "botLevel", id, level: next });
  });
  const remove = lobbyButton("remove" + id, "", "Remove " + name, () => send({ t: "removeBot", id }));
  remove.classList.add("remove");
  remove.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M7 7L17 17M17 7L7 17"/></svg>';
  return [level, remove];
}

function pickColor(color) {
  picked = true;
  send({ t: "color", c: color });
}

/** A few colours at a tap, and the circle for any other. */
function colorPicker(mine) {
  const picker = element("div", "colors");
  const add = (color, label, onClick) => {
    const button = element("button");
    button.dataset.color = color;
    button.style.setProperty("--color", color);
    button.setAttribute("aria-label", label);
    button.addEventListener("click", onClick);
    picker.append(button);
    return button;
  };
  palette.forEach((color, i) => {
    const owner = ownerOf(color);
    const button = add(color, COLOR_NAMES[i] + (owner ? ", taken by " + owner.name : ""), () => pickColor(color));
    button.setAttribute("aria-pressed", color === mine);
    button.disabled = owner;
  });
  const any = add(palette.includes(mine) ? "transparent" : mine, "Any colour", openWheel);
  any.classList.add("any");
  any.setAttribute("aria-pressed", !palette.includes(mine));
  return picker;
}

// ---------------------------------------------------------------- ready

/** For the host, who can start either way. */
function readiness() {
  const guests = state.players.filter((p) => p.online && !p.host && !p.bot);
  const ready = guests.filter((p) => p.ready).length;
  if (!guests.length) return "";
  return ready === guests.length ? "Everyone is ready." : ready + " of " + guests.length + " ready.";
}

function drawReady() {
  for (const label of all(".ready")) {
    label.hidden = isHost || onTv;
    label.querySelector("input").checked = player(myId)?.ready;
  }
}
for (const input of all(".ready input")) input.addEventListener("change", () => send({ t: "ready", on: input.checked }));

function changeSettings() {
  const chosen = Object.fromEntries([...all("#settings :checked")].map((input) => [input.name, input.value]));
  chosen.off = kindsOff();
  localStorage.settings = JSON.stringify(chosen);
  send({ t: "settings", ...chosen });
}
$("settings").addEventListener("change", changeSettings);
onKindsChange(changeSettings);

for (const id of ["start", "again", "go-on"]) $(id).addEventListener("click", () => send({ t: "start" }));
for (const button of all("[data-stop]")) button.addEventListener("click", () => send({ t: "stop" }));

let shownUrl = null;
async function refreshInvitation() {
  if (screenName() !== "lobby") return;
  let urls;
  try {
    urls = (await (await fetch("/info")).json()).urls;
  } catch {
    return; // The connection notice covers this.
  }
  const url = urls[0] ?? "";
  if (url === shownUrl) return;
  shownUrl = url;
  $("qr").hidden = !url;
  if (url) $("qr").src = "/qr.svg?" + encodeURIComponent(url);
  $("address").textContent = url
    ? "Scan to join, or open " + urls.map((u) => u.replace("http://", "")).join(" or ")
    : "Connect to Wi-Fi or turn on your hotspot, so others can join.";
}
setInterval(refreshInvitation, 2000);
new MutationObserver(refreshInvitation).observe(document.body, { attributeFilter: ["data-screen"] });

// ---------------------------------------------------------------- dialogs and sound

for (const button of all("[data-open]")) {
  button.addEventListener("click", async () => {
    const dialog = $(button.dataset.open);
    if (dialog === $("records")) $("clear-records").hidden = !(await loadRecords()) || !isHost;
    dialog.showModal();
  });
}
for (const dialog of all("dialog")) {
  dialog.addEventListener("click", ({ target, clientX: x, clientY: y }) => {
    const box = dialog.getBoundingClientRect();
    const inside = x >= box.left && x <= box.right && y >= box.top && y <= box.bottom;
    if (target === dialog && !inside) dialog.close();
  });
  dialog.addEventListener("close", askAgain);
}

// Clearing can't be undone, so it takes two taps.
let askTimer = 0;
function askAgain() {
  clearTimeout(askTimer);
  $("clear-records").classList.remove("sure");
  $("clear-records").textContent = "Clear all";
}
$("clear-records").addEventListener("click", async () => {
  if (!$("clear-records").classList.contains("sure")) {
    $("clear-records").classList.add("sure");
    $("clear-records").textContent = "Tap again to delete all records";
    askTimer = setTimeout(askAgain, 4000);
    return;
  }
  askAgain();
  send({ t: "clearRecords" });
  await new Promise((done) => setTimeout(done, 150));
  $("clear-records").hidden = !(await loadRecords());
});

function drawSoundButtons() {
  const muted = isMuted();
  for (const button of all("[data-sound]")) {
    button.setAttribute("aria-label", muted ? "Turn sound on" : "Turn sound off");
    if (button.classList.contains("icon")) {
      button.innerHTML = '<svg viewBox="0 0 24 24"><path d="M4 9.5V14.5H7.5L12 18.5V5.5L7.5 9.5Z"/>' +
        (muted ? '<path d="M16 9.5L21 14.5M21 9.5L16 14.5"/>' : '<path d="M15.5 9.5C16.8 11 16.8 13 15.5 14.5M18.5 7C21 10 21 14 18.5 17"/>') + "</svg>";
    } else button.textContent = muted ? "Sound is off" : "Sound is on";
  }
}
for (const button of all("[data-sound]")) {
  button.addEventListener("click", () => {
    setMuted(!isMuted());
    drawSoundButtons();
    play("point");
  });
}
drawSoundButtons();
for (const type of ["pointerdown", "keydown"]) addEventListener(type, wake, true);
wake();

// ---------------------------------------------------------------- the arena and what surrounds it

function layout() {
  const ratio = board.ratio();
  const beside = innerWidth / innerHeight > ratio * 1.1; // Room for scores next to the arena?
  const top = beside ? 0 : HUD_HEIGHT;
  const bottom = innerHeight - (onTv ? 8 : 0); // Some TVs cut off the very edge.
  const width = Math.floor(Math.min(innerWidth, (bottom - top) * ratio));
  const height = Math.floor(width / ratio);
  const left = Math.floor((innerWidth - width) / 2);
  const y = top + Math.floor((bottom - top - height) / 2);
  replay.stop(true); // Its picture would have the wrong size.
  board.place(left, y, width);
  $("game").className = "screen " + (beside ? "beside" : "above");
  $("scores").style.width = beside ? Math.max(48, left - 20) + "px" : "";
  $("caption").style.left = left + width / 2 + "px";
  $("caption").style.top = y + height * 0.18 + "px";
}
addEventListener("resize", () => { if (screenName() === "game") layout(); });

function drawScores(before) {
  const rows = state.players.map((p) => {
    const old = before?.players.find((b) => b.id === p.id);
    const row = element("li", [!p.alive && "out", old && p.score > old.score && "up"].filter(Boolean).join(" "));
    row.style.color = p.color;
    if (state.target) row.append(element("div", "points", p.score));
    row.append(element("div", "name", p.name), effectsOf(p));
    return row;
  });
  if (state.target) rows.push(element("li", "goal", "First to " + state.target));
  $("scores").replaceChildren(...rows);
  $("pause").hidden = !isHost;
}

/** What is at work on a snake. Each blinks before it wears off. */
function effectsOf({ effects }) {
  const row = element("div", "effects");
  // Two that do the same, one for this snake and one for the others, look the same too.
  const longest = new Map();
  for (const [kind, ticks] of effects) if (ticks > (longest.get(nameOfKind(kind))?.ticks ?? 0)) longest.set(nameOfKind(kind), { kind, ticks });
  for (const { kind, ticks } of longest.values()) {
    const mark = icon(kind);
    if (state.phase === "playing" && !state.paused) mark.style.animation = "blink .3s " + (ticks / 60 - 1.2) + "s infinite";
    row.append(mark);
  }
  return row;
}

const FAST = "Fast forward";

function drawCaption() {
  let text = "";
  if (state.paused) text = state.tvAway ? "The TV shows something else" : isHost ? "" : "Paused by " + hostName();
  else if (state.waiting) text = "Waiting for others to come back";
  else if (state.phase === "matchOver") text = (state.winner === myId ? "You win" : nameOf(state.winner) + " wins") + " the match";
  else if (state.phase === "roundOver" && !state.target) text = practiceResult();
  else if (state.phase === "playing" && player(myId) && !snakes.has(myId)) text = "You're in from the next round";
  else if (player(myId)?.autopilot && player(myId).alive) text = "Steer to take over this snake";
  else if (state.fast) text = FAST;
  $("caption").textContent = text;
  $("caption").classList.toggle("aside", text === FAST);
}

function practiceResult() {
  if (onTv) return state.players.filter((p) => snakes.has(p.id)).map((p) => p.name + "'s line was " + metres(board.lengthOf(p.id)) + " long").join();
  const length = board.lengthOf(myId);
  const best = Number(localStorage.best) || 0;
  if (length > best) localStorage.best = length;
  return "Your line was " + metres(length) + " long" + (length < best ? ". Your best is " + metres(best) : best ? ", your best yet" : "");
}

// The space bar should not press them again, because it also says "ready".
$("tools").addEventListener("click", () => document.activeElement.blur());

const pause = (on) => send({ t: "pause", on });
$("pause").addEventListener("click", () => pause(true));
$("resume").addEventListener("click", () => pause(false));

// ---------------------------------------------------------------- steering

const held = []; // What is pressed right now, latest last. The latest one decides.
let lastTurn = 0;

function sendTurn() {
  const turn = held.length ? held[held.length - 1].side : 0;
  $("hints").dataset.turn = turn;
  if (turn === lastTurn) return;
  lastTurn = turn;
  send({ t: "turn", d: turn });
}
function press(key, side) {
  if (held.some((h) => h.key === key)) return;
  held.push({ key, side });
  sendTurn();
}
function release(key) {
  const index = held.findIndex((h) => h.key === key);
  if (index < 0) return;
  held.splice(index, 1);
  sendTurn();
}

const isControl = (target) => target.closest("button, #paused");
$("game").addEventListener("pointerdown", (event) => {
  if (isControl(event.target) || replay.skip()) return;
  press(event.pointerId, event.clientX < innerWidth / 2 ? -1 : 1);
  readyForNextRound();
});
for (const type of ["pointerup", "pointercancel"]) addEventListener(type, (event) => release(event.pointerId));

const KEYS = { ArrowLeft: -1, KeyA: -1, ArrowRight: 1, KeyD: 1 };
addEventListener("keydown", (event) => {
  if (event.repeat || document.querySelector("dialog[open]")) return;
  if (screenName() === "game") {
    if (event.code in KEYS) {
      event.preventDefault();
      press(event.code, KEYS[event.code]);
    } else if (event.code === "Escape" && isHost) pause(!state.paused);
    else if ((event.code === "Space" || event.code === "Enter") && !isControl(event.target) && !replay.skip()) readyForNextRound();
  } else if (event.code === "Enter" && isHost && event.target === document.body) send({ t: "start" });
});
addEventListener("keyup", (event) => release(event.code));
addEventListener("blur", () => { held.length = 0; sendTurn(); });
addEventListener("contextmenu", (event) => { if (event.target !== $("name")) event.preventDefault(); });
// iOS ignores touch-action for some gestures, such as the double-tap zoom.
$("game").addEventListener("touchstart", (event) => { if (!isControl(event.target)) event.preventDefault(); }, { passive: false });
for (const hint of all("#hints p")) {
  const side = hint.dataset.side === "1" ? "right" : "left";
  hint.querySelector("span").textContent = touch ? "Hold here to turn " + side : "Hold the " + side + " arrow key";
}

// ---------------------------------------------------------------- start

// The page was reloaded in the middle of a game, or the app has already asked for the name.
if (onTv || sessionStorage.joined || (inApp && params.has("name"))) join();

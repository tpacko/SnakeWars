// Draws the arena: the lines on one canvas that is only ever added to, everything that moves on another, along with
// the newest bit of each line.
// Lengths are arena units, so the picture is the same on every screen.

import { drawItem } from "./powerups.js";
import { play } from "./sound.js";

const trailsCanvas = document.getElementById("trails");
const headsCanvas = document.getElementById("heads");
const replayCanvas = document.getElementById("replay");
const trails = trailsCanvas.getContext("2d", { alpha: false });
const heads = headsCanvas.getContext("2d");
const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;

const styles = getComputedStyle(document.documentElement);
const ink = (name) => styles.getPropertyValue("--" + name).trim();
const BOARD = ink("board");
const EDGE = ink("edge");
const CHALK = ink("chalk");
const DUST = ink("dust");
const SURROUND = ink("surround");

const texture = new Image();
texture.src = "/board.webp";
texture.onload = () => redrawTrails();

const WIPE_MS = 780;
const LABEL_MS = 1700;
const DUST_MS = 700;
const POP_MS = 220;
const FLASH_MS = 500;
const DIM_MS = 300;

/**
 * How many steps are added to the lines at once. Any change to a canvas costs as much as painting all of it, and
 * a TV can't do that twice for every frame.
 */
const STEPS_AT_ONCE = 30;

/** How far this player sees when the lights are out, and where it is completely dark. */
const SIGHT = 120;
const DARKNESS = 190;
/** How far ahead a blaster notices a line. */
const AIM = 60;

export let arena = { width: 1600, height: 900, radius: 5, itemRadius: 26 };
let scale = 1;
let state = null;
let myId = 0;
let wipeStarted = 0; // While the eraser is at work, the old lines are still on the canvas.

/**
 * id -> { id, x, y, angle, pen, radius, path: [x, y, pen, ...], added, wiped, color }.
 * A pen is half the width of the line, or 0 in a gap. [added] is the last step that is on the canvas with the lines.
 * There is one step in the path for every tick, so all of it can be shown again. [wiped] has the pens that were
 * erased since, as step -> { pen, tick }.
 */
export const snakes = new Map();
const items = new Map(); // id -> { kind, x, y, at, taken }
export const itemsSoFar = []; // All of this round, as { id, kind, x, y, from, until }, in ticks.
let flashedAt = -FLASH_MS; // When all lines were wiped off.
let lights = { on: true, at: -DIM_MS, around: [] }; // The snakes whose surroundings can still be seen.
let wallsOpenUntil = 0; // For this player's snake.
const labels = []; // { text, x, y, color, at }
const dust = []; // { x, y, vx, vy, size, color, at }

export function setArena(size) {
  arena = size;
}

/** Fits the arena into the given box and returns where it ended up. */
export function place(left, top, width) {
  const height = Math.floor((width * arena.height) / arena.width);
  const dpr = Math.min(devicePixelRatio || 1, 3);
  for (const canvas of [trailsCanvas, headsCanvas, replayCanvas]) {
    canvas.width = width * dpr;
    canvas.height = height * dpr;
    canvas.style.cssText = `left:${left}px;top:${top}px;width:${width}px;height:${height}px`;
  }
  scale = trailsCanvas.width / arena.width;
  redrawTrails();
  requestDraw();
}
export const ratio = () => arena.width / arena.height;

/** [id] is 0 on a TV. */
export function update(nextState, id) {
  state = nextState;
  myId = id;
  const me = state.players.find((p) => p.id === id);
  const walls = me?.effects.find(([kind]) => kind === "walls");
  wallsOpenUntil = walls ? performance.now() + walls[1] * 1000 / 60 : 0;
  // A TV shows only what those in the dark see anyway, or else they could just look up.
  const inTheDark = state.players.filter((p) => (!id || p === me) && has(p, "dark")).map((p) => p.id);
  const on = !inTheDark.length;
  if (on !== lights.on) lights = { on, at: performance.now(), around: lights.around };
  if (!on) lights.around = inTheDark;
  requestDraw();
}

const has = (player, wanted) => !!player?.effects.some(([kind]) => kind === wanted);

export function beginRound(list, isNew, lying) {
  const wipe = isNew && snakes.size > 0 && !calm;
  if (wipe && !wipeStarted) drawNewSteps(true);
  snakes.clear();
  labels.length = dust.length = 0;
  for (const [id, x, y, angle, path, color] of list) {
    let radius = arena.radius;
    for (let i = 2; i < path.length; i += 3) radius = path[i] || radius;
    snakes.set(id, { id, x, y, angle, pen: path[path.length - 1], radius, path, added: 0, wiped: new Map(), color });
  }
  items.clear();
  itemsSoFar.length = 0;
  lying.forEach(addItem);
  if (wipe) {
    wipeStarted = performance.now();
    play("wipe");
  } else redrawTrails();
  requestDraw();
}

/** A clean board, for when a match is over. */
export function clear() {
  snakes.clear();
  items.clear();
  labels.length = dust.length = 0;
  redrawTrails();
}

/** Whether a snake went through a wall between these two places, and came out across the board. */
export const jumps = (fromX, fromY, x, y) => Math.abs(x - fromX) > arena.width / 2 || Math.abs(y - fromY) > arena.height / 2;

export function advance(id, x, y, pen) {
  const snake = snakes.get(id);
  if (!snake) return;
  if (wipeStarted) redrawTrails(); // The page was asleep during the countdown.
  const jumped = jumps(snake.x, snake.y, x, y);
  if (pen) snake.radius = pen;
  if (!jumped && (x !== snake.x || y !== snake.y)) snake.angle = Math.atan2(y - snake.y, x - snake.x);
  snake.x = x;
  snake.y = y;
  snake.pen = pen;
  snake.path.push(x, y, pen);
  requestDraw();
}

/** How many ticks a snake has moved for. */
export const ticksOf = (snake) => snake.path.length / 3 - 1;
const now = () => Math.max(0, ...[...snakes.values()].map(ticksOf));

export function addItem([id, kind, x, y]) {
  itemsSoFar.push({ id, kind, x, y, from: now(), until: Infinity });
  items.set(id, { kind, x, y, at: performance.now(), taken: false });
  requestDraw();
}

/** Someone got it. */
export function takeItem(id) {
  const item = items.get(id);
  if (!item) return;
  item.taken = true;
  item.at = performance.now();
  itemsSoFar.find((it) => it.id === id).until = now();
  requestDraw();
}

export const isWholeBoard = (radius) => radius > arena.width;

/** Takes away all lines around a place, or all there are. */
export function erase(x, y, radius) {
  const tick = now();
  for (const snake of snakes.values()) {
    const { path, wiped } = snake;
    for (let i = 0; i < path.length; i += 3) {
      if (!path[i + 2] || Math.hypot(path[i] - x, path[i + 1] - y) >= radius) continue;
      wiped.set(i / 3, { pen: path[i + 2], tick });
      path[i + 2] = 0;
    }
    snake.pen = path[path.length - 1];
  }
  redrawTrails();
  if (isWholeBoard(radius)) flashedAt = calm ? flashedAt : performance.now();
  else raiseDust(x, y, CHALK, 30);
  requestDraw();
}

/** Marks a crash where it happened. An empty text only raises the dust. */
export function crash(id, text) {
  const snake = snakes.get(id);
  if (!snake) return;
  const at = performance.now();
  if (text) labels.push({ text, x: snake.x, y: snake.y, color: snake.color, at, above: 40 });
  raiseDust(snake.x, snake.y, snake.color, 16);
  requestDraw();
}

function raiseDust(x, y, color, specks) {
  if (calm) return;
  const at = performance.now();
  for (let i = 0; i < specks; i++) {
    const direction = Math.random() * 2 * Math.PI;
    const speed = 30 + Math.random() * 110;
    dust.push({ x, y, vx: Math.cos(direction) * speed, vy: Math.sin(direction) * speed, size: 2 + Math.random() * 5, color, at });
  }
}

/** How long a snake's line is by now, gaps included. */
export function lengthOf(id) {
  const path = snakes.get(id)?.path ?? [];
  let length = 0;
  for (let i = 3; i < path.length; i += 3) {
    if (!jumps(path[i - 3], path[i - 2], path[i], path[i + 1])) length += Math.hypot(path[i] - path[i - 3], path[i + 1] - path[i - 2]);
  }
  return length;
}

/** A small text beside this player's own snake, on the side away from its line. */
export function cheer(text) {
  const snake = snakes.get(myId);
  if (!snake) return;
  const across = snake.angle + Math.PI / 2;
  const last = labels.findIndex((label) => label.mine);
  if (last >= 0) labels.splice(last, 1); // Two at once could not be read.
  labels.push({ mine: true, text, x: snake.x + Math.cos(across) * 46, y: snake.y + Math.sin(across) * 46, color: CHALK, at: performance.now(), above: 0 });
}

function cleanBoard(x, y, width, height) {
  trails.save();
  trails.beginPath();
  trails.rect(x, y, width, height);
  trails.clip();
  paintBoard(trails);
  trails.restore();
}

/** An empty board. The context has to be set to arena units. */
export function paintBoard(context) {
  context.fillStyle = BOARD;
  context.fillRect(0, 0, arena.width, arena.height);
  if (texture.complete && texture.naturalWidth) context.drawImage(texture, 0, 0, arena.width, arena.height);
  context.strokeStyle = EDGE;
  context.lineWidth = 3;
  context.strokeRect(1.5, 1.5, arena.width - 3, arena.height - 3);
}

function redrawTrails() {
  wipeStarted = 0;
  trails.setTransform(scale, 0, 0, scale, 0, 0);
  trails.lineCap = trails.lineJoin = "round";
  cleanBoard(0, 0, arena.width, arena.height);
  for (const snake of snakes.values()) {
    drawLine(trails, snake);
    snake.added = ticksOf(snake);
  }
}

/** Draws what the lines have grown by since they were last added to, and adds it once it is enough. */
function drawNewSteps(add = false) {
  for (const snake of snakes.values()) add ||= ticksOf(snake) - snake.added >= STEPS_AT_ONCE;
  for (const snake of snakes.values()) {
    if (ticksOf(snake) === snake.added) continue;
    // Goes over the last few steps again, or else the round ends would show as beads.
    drawLine(add ? trails : heads, snake, Math.max(0, snake.added - 2));
    if (add) snake.added = ticksOf(snake);
  }
}

/** A snake's pen at one step of its path, as it was at some [tick]. */
export const penAt = ({ path, wiped }, step, tick = Infinity) => path[step * 3 + 2] || (wiped.get(step)?.tick > tick ? wiped.get(step).pen : 0);

/** A snake's line between two steps of its path, as it was at some [tick]. */
export function drawLine(context, snake, from = 0, to = ticksOf(snake), tick = Infinity) {
  const { path, color } = snake;
  context.strokeStyle = color;
  let width = 0;
  for (let step = from; step <= Math.min(to, ticksOf(snake)); step++) {
    const pen = penAt(snake, step, tick);
    if (!pen) continue;
    if (pen !== width) {
      if (width) context.stroke();
      context.beginPath();
      context.lineWidth = pen * 2;
      width = pen;
    }
    const i = step * 3;
    const joined = step && penAt(snake, step - 1, tick) && !jumps(path[i - 3], path[i - 2], path[i], path[i + 1]);
    context.moveTo(joined ? path[i - 3] : path[i] - 0.01, joined ? path[i - 2] : path[i + 1]);
    context.lineTo(path[i], path[i + 1]);
  }
  if (width) context.stroke();
}

let drawRequested = false;
function requestDraw() {
  if (drawRequested) return;
  drawRequested = true;
  requestAnimationFrame(draw);
}

function draw(now) {
  drawRequested = false;
  if (!state) return;
  heads.setTransform(1, 0, 0, 1, 0, 0);
  heads.clearRect(0, 0, headsCanvas.width, headsCanvas.height);
  heads.setTransform(scale, 0, 0, scale, 0, 0);
  heads.lineCap = heads.lineJoin = "round";
  if (wipeStarted) drawEraser(now);
  else drawNewSteps();

  drawItems(now);
  drawOpenWalls(now);
  const over = state.phase === "roundOver" || state.phase === "matchOver";
  for (const snake of snakes.values()) {
    const player = state.players.find((p) => p.id === snake.id);
    if (!player?.alive) continue;
    drawHead(snake, player);
    if (state.phase === "countdown") introduce(snake, player);
    else if (over && state.target) {
      heads.strokeStyle = snake.color;
      heads.lineWidth = 4;
      circle(snake.x, snake.y, 24);
      heads.stroke();
      write(player.name, snake.x, snake.y, 34, 52);
    }
  }
  drawDust(now);
  drawFlash(now);
  drawDarkness(now);
  drawLabels(now);
  if (state.phase === "countdown" && !state.paused) {
    heads.fillStyle = CHALK;
    write(String(state.count), arena.width / 2, arena.height / 2, 200);
  }
}

/** A ghost is hollow, and a blaster shows how far it reaches. */
function drawHead(snake, player) {
  heads.fillStyle = heads.strokeStyle = snake.color;
  if (has(player, "ghost")) {
    heads.lineWidth = 3;
    circle(snake.x, snake.y, snake.radius * 1.5 + 3);
    heads.stroke();
  } else {
    circle(snake.x, snake.y, snake.radius * 1.5);
    heads.fill();
  }
  if (!has(player, "blaster")) return;
  for (let ahead = 22; ahead <= AIM; ahead += 19) {
    circle(snake.x + Math.cos(snake.angle) * ahead, snake.y + Math.sin(snake.angle) * ahead, 2.5);
    heads.fill();
  }
}

function drawFlash(now) {
  const age = Math.max(0, now - flashedAt) / FLASH_MS;
  if (age >= 1) return;
  heads.globalAlpha = (1 - age) * .4;
  heads.fillStyle = DUST;
  heads.fillRect(0, 0, arena.width, arena.height);
  heads.globalAlpha = 1;
  requestDraw();
}

/** Leaves only what is close to this player's snake, or on a TV to any that the lights are out for. */
function drawDarkness(now) {
  const age = calm ? 1 : Math.min(1, Math.max(0, now - lights.at) / DIM_MS);
  const around = lights.around.map((id) => snakes.get(id)).filter(Boolean);
  if (age < 1) requestDraw();
  else if (lights.on) return;
  if (!around.length) return;
  heads.globalAlpha = lights.on ? 1 - age : age;
  if (around.length > 1) heads.drawImage(shadeAround(around), 0, 0, arena.width, arena.height);
  else {
    heads.fillStyle = shadeFrom(heads, around[0], "transparent", SURROUND);
    heads.fillRect(0, 0, arena.width, arena.height);
  }
  heads.globalAlpha = 1;
}

function shadeFrom(context, { x, y }, near, far) {
  const shade = context.createRadialGradient(x, y, SIGHT, x, y, DARKNESS);
  shade.addColorStop(0, near);
  shade.addColorStop(1, far);
  return shade;
}

/** Darkness with several holes. It is soft enough to be drawn small. */
const shadeCanvas = document.createElement("canvas");
function shadeAround(list) {
  const context = shadeCanvas.getContext("2d");
  shadeCanvas.width = arena.width / 4;
  shadeCanvas.height = arena.height / 4;
  context.scale(.25, .25);
  context.fillStyle = SURROUND;
  context.fillRect(0, 0, arena.width, arena.height);
  context.globalCompositeOperation = "destination-out";
  for (const snake of list) {
    context.fillStyle = shadeFrom(context, snake, SURROUND, "transparent");
    context.fillRect(0, 0, arena.width, arena.height);
  }
  return shadeCanvas;
}

/** Wipes last round's lines off in three strokes, like a duster would. */
function drawEraser(now) {
  const strokes = 3;
  const height = arena.height / strokes;
  const done = Math.max(0, (now - wipeStarted) / WIPE_MS) * strokes;
  if (done >= strokes) {
    redrawTrails();
    return;
  }
  const row = Math.floor(done);
  const reach = (done - row) * arena.width;
  const leftwards = row % 2 === 1;
  if (row) cleanBoard(0, 0, arena.width, row * height);
  cleanBoard(leftwards ? arena.width - reach : 0, row * height, reach, height);
  heads.fillStyle = DUST;
  heads.beginPath();
  // Browsers older than 2022 have no round corners here and ignore the radius.
  (heads.roundRect ?? heads.rect).call(heads, (leftwards ? arena.width - reach : reach) - 36, row * height + 14, 72, height - 28, 16);
  heads.fill();
  requestDraw();
}

function drawItems(now) {
  for (const [id, item] of items) {
    const age = calm ? 1 : Math.min(1, Math.max(0, now - item.at) / POP_MS);
    if (age < 1) requestDraw();
    else if (item.taken) {
      items.delete(id);
      continue;
    }
    // Pops up a little too big at first, and swells and fades once taken.
    const size = item.taken ? 1 + age * .6 : 1 + 2.2 * (age - 1) ** 3 + 1.2 * (age - 1) ** 2;
    heads.save();
    heads.globalAlpha = item.taken ? 1 - age : 1;
    heads.translate(item.x, item.y);
    heads.scale(size, size);
    drawItem(heads, item.kind, arena.itemRadius);
    heads.restore();
  }
}

/** While this player's snake can go through walls. Blinks before they close. */
function drawOpenWalls(now) {
  const left = wallsOpenUntil - now;
  const playing = state.phase === "playing" && !state.paused;
  if (!wallsOpenUntil || !snakes.has(myId) || (playing && left < 1200 && Math.floor(left / 150) % 2)) return;
  heads.save();
  heads.strokeStyle = snakes.get(myId).color;
  heads.lineWidth = 10;
  heads.setLineDash([28, 24]);
  heads.strokeRect(3, 3, arena.width - 6, arena.height - 6);
  heads.restore();
}

function drawDust(now) {
  for (const speck of dust) {
    const age = Math.max(0, now - speck.at) / DUST_MS;
    if (age >= 1) continue;
    const travelled = 1 - (1 - age) ** 3;
    heads.globalAlpha = 1 - age;
    heads.fillStyle = speck.color;
    circle(speck.x + speck.vx * travelled, speck.y + speck.vy * travelled, speck.size);
    heads.fill();
    requestDraw();
  }
  heads.globalAlpha = 1;
}

function drawLabels(now) {
  for (const label of labels) {
    const age = Math.max(0, now - label.at) / LABEL_MS;
    if (age >= 1) continue;
    heads.globalAlpha = Math.min(1, (1 - age) * 3);
    heads.fillStyle = label.color;
    write(label.text, label.x, label.y, 34, label.above);
    requestDraw();
  }
  heads.globalAlpha = 1;
}

/** Before the start: shows whose snake this is and where it is heading. */
function introduce(snake, player) {
  const mine = snake.id === myId;
  const reach = mine ? 110 : 70;
  const cos = Math.cos(snake.angle);
  const sin = Math.sin(snake.angle);
  const tipX = snake.x + cos * reach;
  const tipY = snake.y + sin * reach;
  heads.strokeStyle = snake.color;
  heads.lineCap = heads.lineJoin = "round";
  heads.lineWidth = mine ? 8 : 5;
  heads.beginPath();
  heads.moveTo(snake.x + cos * 24, snake.y + sin * 24);
  heads.lineTo(tipX, tipY);
  for (const side of [-2.5, 2.5]) {
    heads.moveTo(tipX, tipY);
    heads.lineTo(tipX + Math.cos(snake.angle + side) * 22, tipY + Math.sin(snake.angle + side) * 22);
  }
  heads.stroke();
  // The name goes behind the snake, clear of the arrow.
  write(mine ? "You" : player.name, snake.x, snake.y + (sin > 0 ? -44 : 44), mine ? 48 : 34);
}

function circle(x, y, radius) {
  heads.beginPath();
  heads.arc(x, y, radius, 0, 2 * Math.PI);
}

/** Centred on x, [above] units above y (or below it, near the top), inside the arena and readable on top of lines. */
function write(text, x, y, size, above = 0) {
  heads.font = `600 ${size}px Fredoka, system-ui, sans-serif`;
  heads.textAlign = "center";
  heads.textBaseline = "middle";
  const half = heads.measureText(text).width / 2 + 16;
  const inside = Math.min(Math.max(x, half), arena.width - half);
  const middle = y - above < size ? y + above : y - above;
  heads.strokeStyle = BOARD;
  heads.lineWidth = size / 4;
  heads.lineJoin = "round";
  heads.strokeText(text, inside, middle);
  heads.fillText(text, inside, middle);
}

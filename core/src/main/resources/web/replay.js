// Shows a crash once more, from close by and in slow motion. The game goes on underneath.

import { arena, drawLine, itemsSoFar, jumps, paintBoard, penAt, snakes, ticksOf } from "./board.js";
import { drawItem } from "./powerups.js";

const canvas = document.getElementById("replay");
const context = canvas.getContext("2d", { alpha: false });
const note = document.getElementById("replay-note");
const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
const CHALK = getComputedStyle(document.documentElement).getPropertyValue("--chalk").trim();

const TICKS = 120; // How much of the round it shows.
const PLAY_MS = 3200;
const HOLD_MS = 900; // On the crash itself.
const ZOOM_MS = 280;
const SETTLE_MS = 400; // Taps before that were still meant for steering.
const ROOM = 70; // Around what the snake did, in arena units.
const MAX_ZOOM = 2.8;

let current = null; // { startedAt, view, done }

/** Everything drawn before the replay starts. Only drawn again if some of it was erased meanwhile. */
const past = document.createElement("canvas");
const pastContext = past.getContext("2d", { alpha: false });

/** The part of the arena where the snake was, up to its crash. Same shape as the arena itself. */
function viewOf({ path }, first, last) {
  let [left, top] = [path[last * 3], path[last * 3 + 1]];
  let [right, bottom] = [left, top];
  for (let i = last * 3 - 3; i >= first * 3 && !jumps(path[i], path[i + 1], path[i + 3], path[i + 4]); i -= 3) {
    left = Math.min(left, path[i]);
    right = Math.max(right, path[i]);
    top = Math.min(top, path[i + 1]);
    bottom = Math.max(bottom, path[i + 1]);
  }
  const wanted = Math.max(right - left + 2 * ROOM, (bottom - top + 2 * ROOM) * arena.width / arena.height);
  const zoom = Math.min(MAX_ZOOM, Math.max(1, arena.width / wanted));
  const inside = (middle, size) => Math.min(Math.max(middle - size / zoom / 2, 0), size - size / zoom);
  return { zoom, x: inside((left + right) / 2, arena.width), y: inside((top + bottom) / 2, arena.height) };
}

/**
 * Shows how snake [id] crashed at [tick], and into whom. Done when it has ended or was skipped.
 */
export function show({ id, by, tick: last, text }) {
  const snake = snakes.get(id);
  if (!snake || last < 1) return Promise.resolve();
  const first = Math.max(0, last - TICKS);
  const view = viewOf(snake, first, last);
  const cast = [...snakes.values()].sort((a, b) => (a === snake) - (b === snake)); // On top of what it runs into.
  const scale = canvas.width / arena.width * view.zoom;
  past.width = canvas.width;
  past.height = canvas.height;
  for (const it of [context, pastContext]) {
    it.setTransform(scale, 0, 0, scale, -view.x * scale, -view.y * scale);
    it.lineCap = it.lineJoin = "round";
  }
  /** Whoever has nothing to do with it stays in the background. */
  const fade = (it) => it === snake || it.id === by ? 1 : .3;
  const wipes = [...new Set(cast.flatMap(({ wiped }) => [...wiped.values()].map(({ tick }) => tick)))];
  let drawnAt = -1;
  function drawPast(tick) {
    if (drawnAt >= 0 && !wipes.some((wipe) => wipe > drawnAt && wipe <= tick)) return;
    drawnAt = tick;
    paintBoard(pastContext);
    for (const it of cast) {
      pastContext.globalAlpha = fade(it);
      drawLine(pastContext, it, 0, first, tick);
    }
    pastContext.globalAlpha = 1;
  }

  /** [time] is in ticks too, but between two of them things are drawn on their way. */
  function draw(time, sinceCrash) {
    const tick = Math.floor(time);
    drawPast(tick);
    context.save();
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.drawImage(past, 0, 0);
    context.restore();
    for (const { kind, x, y, from, until } of itemsSoFar) {
      if (tick < from || tick >= until) continue;
      context.save();
      context.translate(x, y);
      drawItem(context, kind, arena.itemRadius);
      context.restore();
    }
    for (const it of cast) {
      context.globalAlpha = fade(it);
      drawLine(context, it, first + 1, tick, tick);
      if (ticksOf(it) >= time) drawHead(it, tick, time - tick);
    }
    context.globalAlpha = 1;
    if (sinceCrash > 0) drawCrash(snake.path[last * 3], snake.path[last * 3 + 1], calm ? 1 : Math.min(1, sinceCrash / 250));
  }

  canvas.hidden = note.hidden = false;
  note.querySelector("p").textContent = text;
  // Never on top of the crash.
  note.classList.toggle("top", snake.path[last * 3 + 1] > view.y + arena.height / view.zoom / 2);
  zoom(view, false);
  return new Promise((done) => {
    const mine = current = { startedAt: performance.now(), view, done };
    const step = (now) => {
      if (current !== mine) return;
      const played = Math.min(1, Math.max(0, now - mine.startedAt - ZOOM_MS) / PLAY_MS);
      const held = now - mine.startedAt - ZOOM_MS - PLAY_MS;
      if (held > HOLD_MS) return stop();
      // At full speed first, and slower and slower towards the crash.
      draw(first + (last - first) * (1 - (1 - played) ** 1.7), held);
      requestAnimationFrame(step);
    };
    step(mine.startedAt);
  });
}

function drawHead(snake, tick, part) {
  const { path, color } = snake;
  const i = tick * 3;
  let [x, y] = [path[i], path[i + 1]];
  let pen = penAt(snake, tick, tick);
  if (part > 0 && !jumps(x, y, path[i + 3], path[i + 4])) {
    const [toX, toY] = [x + (path[i + 3] - x) * part, y + (path[i + 4] - y) * part];
    const next = penAt(snake, tick + 1, tick + 1);
    if (pen && next) {
      context.strokeStyle = color;
      context.lineWidth = next * 2;
      context.beginPath();
      context.moveTo(x, y);
      context.lineTo(toX, toY);
      context.stroke();
    }
    pen = next;
    [x, y] = [toX, toY];
  }
  context.fillStyle = color;
  context.beginPath();
  context.arc(x, y, (pen || arena.radius) * 1.5, 0, 2 * Math.PI);
  context.fill();
}

/** Chalk marks bursting out from where it happened. */
function drawCrash(x, y, age) {
  const reach = 1 - (1 - age) ** 3;
  context.strokeStyle = CHALK;
  context.lineWidth = 3.5;
  context.beginPath();
  for (let i = 0; i < 8; i++) {
    const direction = (i + .5) * Math.PI / 4;
    const [cos, sin] = [Math.cos(direction), Math.sin(direction)];
    context.moveTo(x + cos * 20, y + sin * 20);
    context.lineTo(x + cos * (20 + 16 * reach), y + sin * (20 + 16 * reach));
  }
  context.stroke();
}

/** Grows out of its place on the board, or goes back there. */
function zoom(view, away) {
  if (calm) return Promise.resolve();
  const small = { transform: `translate(${view.x / arena.width * 100}%, ${view.y / arena.height * 100}%) scale(${1 / view.zoom})` };
  const large = { transform: "none" };
  const moving = canvas.animate(away ? [large, small] : [small, large], { duration: ZOOM_MS, easing: "cubic-bezier(.3, 0, .2, 1)" });
  return moving.finished.catch(() => {});
}

/** For when nobody needs to see the rest. Returns false if nothing is being shown. */
export function skip() {
  if (!current) return false;
  if (performance.now() - current.startedAt > SETTLE_MS) stop();
  return true;
}

export async function stop(atOnce = false) {
  const last = current;
  if (!last) return;
  current = null;
  note.hidden = true;
  if (!atOnce) await zoom(last.view, true);
  if (!current) canvas.hidden = true;
  last.done();
}

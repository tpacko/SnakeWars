// What the power-ups look like, what they are called and which of them are in the game. Round ones change the
// snake that gets them, square ones everybody else's, and diamonds can hit anyone.

import { element, TICK_BOX } from "./results.js";

const WAVE = "M3 14C6 5 10 5 12 12S18 19 21 10";
const ARROWS = "M5 5.5L11.5 12L5 18.5M12.5 5.5L19 12L12.5 18.5";
const SNAIL = "M2.5 19.5H16C19 19.5 20 18 20 15V9M20 9L17.8 5M20 9L22.4 5.4M15.5 13A5.8 5.8 0 1 0 9.7 19M11.5 13A2 2 0 1 0 9.5 15";

/** Icons are drawn in lines on a 24 by 24 grid. */
const KINDS = {
  thin: { target: "self", name: "Thin line", path: WAVE, width: 1.7 },
  fast: { target: "self", name: "Faster", path: ARROWS, width: 3 },
  slow: { target: "self", name: "Slower", path: SNAIL, width: 2.2 },
  walls: { target: "self", name: "Through walls", path: "M12 1.5V6.5M12 17.5V22.5M3 12H20M15 7L20.5 12L15 17", width: 2.8 },
  ghost: { target: "self", name: "Ghost", note: "Passes lines, leaves none", path: "M5 20.5V11A7 7 0 0 1 19 11V20.5L15.5 17.5L12 20.5L8.5 17.5ZM9.5 11V11.6M14.5 11V11.6", width: 2.3 },
  blaster: { target: "self", name: "Blaster", note: "Shoots a hole in a line", path: "M17.5 12A5.5 5.5 0 1 0 6.5 12A5.5 5.5 0 1 0 17.5 12M12 2V7.5M12 16.5V22M2 12H7.5M16.5 12H22", width: 2.4 },
  thick: { target: "others", name: "Thick line", path: WAVE, width: 6 },
  fastOthers: { target: "others", name: "Faster", path: ARROWS, width: 3 },
  slowOthers: { target: "others", name: "Slower", path: SNAIL, width: 2.2 },
  reversed: { target: "others", name: "Reversed", path: "M4 7.5H19.5M15 3L19.5 7.5L15 12M20 16.5H4.5M9 12L4.5 16.5L9 21", width: 2.6 },
  square: { target: "others", name: "Square turns", note: "Right angles only", path: "M3 19.5H9.5V12H15.5V4.5H21", width: 3 },
  dark: { target: "others", name: "Lights out", note: "See only what's close", path: "M20 14.5A8.6 8.6 0 1 1 9.8 4A7 7 0 0 0 20 14.5Z", width: 2.5 },
  eraser: { target: "everyone", name: "Eraser", note: "Wipes all lines off", path: "M8 19.5L3.5 15L14 4.5L20.5 11L12 19.5ZM9 9.5L15.5 16M12 19.5H21", width: 2.4 },
  mystery: { target: "everyone", name: "Mystery", note: "Any of these, good or bad", path: "M7.5 8.3A4.5 4.5 0 1 1 13.7 12.5C12.4 13.1 12 13.9 12 15.3M12 20V20.1", width: 3.4 },
};
for (const kind of Object.values(KINDS)) kind.shape = new Path2D(kind.path);

export const COUNT = Object.keys(KINDS).length;
export const nameOf = (kind) => KINDS[kind].name;
/** Whether it makes things harder for whoever it changes. */
export const isBad = (kind) => KINDS[kind].target === "others";

export function icon(kind) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("class", "effect");
  svg.innerHTML = '<path d="' + KINDS[kind].path + '" stroke-width="' + KINDS[kind].width + '"/>';
  return svg;
}

const styles = getComputedStyle(document.documentElement);
const COLORS = { self: "--snake-6", others: "--snake-2", everyone: "--snake-1", icon: "--surround" };
for (const use in COLORS) COLORS[use] = styles.getPropertyValue(COLORS[use]).trim();

/** Around the origin. [radius] is how close a snake's edge has to come. */
export function drawItem(context, kind, radius) {
  const { target, shape, width } = KINDS[kind];
  const side = radius * 1.84;
  context.save();
  context.fillStyle = COLORS[target];
  context.beginPath();
  if (target === "self") context.arc(0, 0, radius, 0, 2 * Math.PI);
  else {
    if (target === "everyone") context.rotate(Math.PI / 4);
    // Browsers older than 2022 have no round corners here and ignore the radius.
    (context.roundRect ?? context.rect).call(context, -side / 2, -side / 2, side, side, radius * .3);
  }
  context.fill();
  context.restore();
  context.save();
  const size = radius / 24 * (target === "everyone" ? 1.24 : 1.36);
  context.scale(size, size);
  context.translate(-12, -12);
  context.strokeStyle = COLORS.icon;
  context.lineWidth = width;
  context.lineCap = context.lineJoin = "round";
  context.stroke(shape);
  context.restore();
}

function picture(kind) {
  const canvas = element("canvas");
  canvas.width = canvas.height = 108;
  const context = canvas.getContext("2d");
  context.translate(54, 54);
  drawItem(context, kind, 40);
  return canvas;
}

// ---------------------------------------------------------------- choosing them

const dialog = document.getElementById("power-ups");
const everything = document.getElementById("all-kinds");
const ticks = [];
for (const [kind, { target, name, note }] of Object.entries(KINDS)) {
  const row = element("label", "tick");
  row.innerHTML = '<input type="checkbox" value="' + kind + '">' + TICK_BOX;
  const text = element("span", "", name);
  if (note) text.append(element("small", "", note));
  row.append(picture(kind), text);
  ticks.push(row.firstChild);
  dialog.querySelector('[data-target="' + target + '"]').append(row);
}

/** Shows which ones are in the game. Only the host can change that. */
export function updateKinds(off, isHost) {
  for (const tick of ticks) {
    tick.checked = !off.includes(tick.value);
    tick.disabled = !isHost;
  }
  everything.checked = !off.length;
  everything.parentElement.hidden = !isHost;
}

export const kindsOff = () => ticks.filter((tick) => !tick.checked).map((tick) => tick.value);

/** Calls back whenever the host has changed something. */
export function onKindsChange(callback) {
  everything.addEventListener("change", () => { for (const tick of ticks) tick.checked = everything.checked; });
  dialog.addEventListener("change", callback);
}

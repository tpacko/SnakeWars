// The colour circle: every hue around the rim, paler towards the middle. Everything on it shows up well on
// the board. Parts that look too much like someone else's colour are dimmed.

import { element, snakeMark } from "./results.js";

const $ = (id) => document.getElementById(id);
const RIM = ["#ee4b42", "#f7911f", "#fff06b", "#72e07a", "#3fe0d2", "#4fb8ff", "#9b7bff", "#ff7fd0"].map(lab);
const MIDDLE = lab("#ffffff");

const canvas = $("wheel").querySelector("canvas");
const SIZE = canvas.width;

let others = []; // { name, color, lab }
let me = null;
let limit = 0; // How different colours have to be.
let pick = () => {};
let spot = null; // { turn, out }: the place last picked, so that the marker stays exactly there.
let trying = false;

// ---------------------------------------------------------------- colours

// OKLab: colours as places in space, where equal distances look equally different. The same as in Palette.kt.
function lab(color) {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(color.slice(i, i + 2), 16) / 255;
    return c <= .04045 ? c / 12.92 : ((c + .055) / 1.055) ** 2.4;
  });
  const l = Math.cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b);
  const m = Math.cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b);
  const s = Math.cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b);
  return [
    .2104542553 * l + .793617785 * m - .0040720468 * s,
    1.9779984951 * l - 2.428592205 * m + .4505937099 * s,
    .0259040371 * l + .7827717662 * m - .808675766 * s,
  ];
}

function rgb([lightness, a, b]) {
  const l = (lightness + .3963377774 * a + .2158037573 * b) ** 3;
  const m = (lightness - .1055613458 * a - .0638541728 * b) ** 3;
  const s = (lightness - .0894841775 * a - 1.291485548 * b) ** 3;
  return [
    4.0767416621 * l - 3.3077115913 * m + .2309699292 * s,
    -1.2684380046 * l + 2.6097574011 * m - .3413193965 * s,
    -.0041960863 * l - .7034186147 * m + 1.707614701 * s,
  ].map((c) => {
    const light = Math.min(1, Math.max(0, c));
    return Math.round(255 * (light <= .0031308 ? 12.92 * light : 1.055 * light ** (1 / 2.4) - .055));
  });
}

const hex = (color) => "#" + rgb(color).map((c) => c.toString(16).padStart(2, "0")).join("");
const difference = (a, b) => Math.hypot(a[0] - b[0], a[1] - b[1], a[2] - b[2]);
const mix = (a, b, share) => a.map((value, i) => value + (b[i] - value) * share);

/** [turn] is how far around the circle, [out] how far from the middle; both from 0 to 1. */
function colorAt({ turn, out }) {
  const place = (((turn % 1) + 1) % 1) * RIM.length;
  const from = Math.floor(place);
  return mix(MIDDLE, mix(RIM[from], RIM[(from + 1) % RIM.length], place - from), out);
}

const places = new Map(); // By colour, because searching takes a while.

function placeOf(color) {
  if (spot && hex(colorAt(spot)) === color) return spot;
  if (!places.has(color)) places.set(color, findPlace(lab(color)));
  return places.get(color);
}

function findPlace(wanted) {
  let best = null;
  let nearest = Infinity;
  for (let turn = 0; turn < 1; turn += 1 / 160) {
    for (let out = 0; out <= 1; out += 1 / 20) {
      const away = difference(colorAt({ turn, out }), wanted);
      if (away < nearest) [nearest, best] = [away, { turn, out }];
    }
  }
  return best;
}

/** The other player who already has a colour like this one. */
export function ownerOf(color) {
  const wanted = lab(color);
  return others.find((other) => difference(other.lab, wanted) < limit);
}

// ---------------------------------------------------------------- the circle

let discs = null; // The colour of every pixel, or null outside the circle.

function paint() {
  discs ??= Array.from({ length: SIZE * SIZE }, (_, i) => {
    const x = ((i % SIZE) + .5) * 2 / SIZE - 1;
    const y = (Math.floor(i / SIZE) + .5) * 2 / SIZE - 1;
    if (x * x + y * y > 1) return null;
    const color = colorAt({ turn: Math.atan2(y, x) / (2 * Math.PI), out: Math.hypot(x, y) });
    return { color, rgb: rgb(color), edge: Math.min(1, (1 - Math.hypot(x, y)) * SIZE / 2) };
  });
  const context = canvas.getContext("2d");
  const image = context.createImageData(SIZE, SIZE);
  discs.forEach((pixel, i) => {
    if (!pixel) return;
    const room = Math.min(1, ...others.map((other) => (difference(other.lab, pixel.color) - limit) / .004));
    image.data.set(pixel.rgb, i * 4);
    image.data[i * 4 + 3] = 255 * pixel.edge * (.14 + .86 * Math.max(0, room));
  });
  context.putImageData(image, 0, 0);
}

function marker(className, color, name) {
  const { turn, out } = className === "mine" && trying ? spot : placeOf(color);
  const mark = element("div", "spot " + className, name);
  mark.style.setProperty("--color", color);
  mark.style.left = 50 + 50 * out * Math.cos(turn * 2 * Math.PI) + "%";
  mark.style.top = 50 + 50 * out * Math.sin(turn * 2 * Math.PI) + "%";
  return mark;
}

function draw() {
  if (!me || !$("color").open) return;
  const color = trying ? hex(colorAt(spot)) : me.color;
  $("wheel").querySelector("div").replaceChildren(
    ...others.map((other) => marker("other", other.color, other.name)),
    marker("mine", color, ""),
  );
  $("wheel").setAttribute("aria-valuenow", Math.round(placeOf(color).turn * 100));
  $("wheel").setAttribute("aria-valuetext", color);
  $("color-mine").replaceChildren(snakeMark(color), element("span", "name", me.name));
}

function tryOut(place) {
  spot = place;
  const color = hex(colorAt(spot));
  const owner = ownerOf(color);
  $("color-note").textContent = owner ? "Too close to " + owner.name + "'s colour" : "";
  if (!owner) pick(color);
  draw();
}

const wheel = $("wheel");
function follow(event) {
  const box = wheel.getBoundingClientRect();
  const x = (event.clientX - box.left) * 2 / box.width - 1;
  const y = (event.clientY - box.top) * 2 / box.height - 1;
  tryOut({ turn: Math.atan2(y, x) / (2 * Math.PI), out: Math.min(1, Math.hypot(x, y)) });
}
wheel.addEventListener("pointerdown", (event) => {
  wheel.setPointerCapture(event.pointerId);
  trying = true;
  follow(event);
});
wheel.addEventListener("pointermove", (event) => { if (trying) follow(event); });
for (const type of ["pointerup", "pointercancel", "blur"]) wheel.addEventListener(type, () => {
  trying = false;
  draw();
});
const STEPS = { ArrowRight: [1 / 48, 0], ArrowLeft: [-1 / 48, 0], ArrowUp: [0, .1], ArrowDown: [0, -.1] };
wheel.addEventListener("keydown", (event) => {
  const step = STEPS[event.key];
  if (!step) return;
  event.preventDefault();
  // Goes on from a colour that wasn't allowed, or else there would be no way across.
  const { turn, out } = trying ? spot : placeOf(me.color);
  trying = true;
  tryOut({ turn: turn + step[0], out: Math.min(1, Math.max(0, out + step[1])) });
});

// ---------------------------------------------------------------- for the lobby

export function setUpWheel(colorDistance, onPick) {
  limit = colorDistance;
  pick = onPick;
}

export function openWheel() {
  $("color-note").textContent = "";
  $("color").showModal();
  paint();
  draw();
}

export function updateWheel(players, myId) {
  const taken = JSON.stringify(others.map((other) => [other.name, other.color]));
  me = players.find((p) => p.id === myId);
  others = players.filter((p) => p !== me && !p.bot) // An AI player gives up its colour.
    .map(({ name, color }) => ({ name, color, lab: lab(color) }));
  if ($("color").open && taken !== JSON.stringify(others.map((other) => [other.name, other.color]))) paint();
  draw();
}

// What the power-ups look like and what they are called. Round ones change the snake that gets them,
// square ones everybody else's.

import { element } from "./results.js";

const WAVE = "M3 14C6 5 10 5 12 12S18 19 21 10";

/** Icons are drawn in lines on a 24 by 24 grid. */
const KINDS = {
  thin: { name: "Thin line", path: WAVE, width: 1.7 },
  thick: { name: "Thick line", path: WAVE, width: 6 },
  fast: { name: "Faster", path: "M5 5.5L11.5 12L5 18.5M12.5 5.5L19 12L12.5 18.5", width: 3 },
  slow: { name: "Slower", path: "M2.5 19.5H16C19 19.5 20 18 20 15V9M20 9L17.8 5M20 9L22.4 5.4M15.5 13A5.8 5.8 0 1 0 9.7 19M11.5 13A2 2 0 1 0 9.5 15", width: 2.2 },
  walls: { name: "Through walls", path: "M12 1.5V6.5M12 17.5V22.5M3 12H20M15 7L20.5 12L15 17", width: 2.8 },
  reversed: { name: "Reversed", path: "M4 7.5H19.5M15 3L19.5 7.5L15 12M20 16.5H4.5M9 12L4.5 16.5L9 21", width: 2.6 },
};
for (const kind of Object.values(KINDS)) kind.shape = new Path2D(kind.path);

export const nameOf = (kind) => KINDS[kind].name;

export function icon(kind) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("class", "effect");
  svg.innerHTML = '<path d="' + KINDS[kind].path + '" stroke-width="' + KINDS[kind].width + '"/>';
  return svg;
}

/** Around the origin. [radius] is how close a snake's edge has to come. */
export function drawItem(context, { kind, forOthers }, radius, colors) {
  context.fillStyle = forOthers ? colors.others : colors.own;
  context.beginPath();
  if (forOthers) (context.roundRect ?? context.rect).call(context, -radius * .92, -radius * .92, radius * 1.84, radius * 1.84, radius * .3);
  else context.arc(0, 0, radius, 0, 2 * Math.PI);
  context.fill();
  const size = radius / 24 * 1.36;
  context.scale(size, size);
  context.translate(-12, -12);
  context.strokeStyle = colors.icon;
  context.lineWidth = KINDS[kind].width;
  context.lineCap = context.lineJoin = "round";
  context.stroke(KINDS[kind].shape);
}

for (const list of document.querySelectorAll("[data-kinds]")) {
  list.append(...list.dataset.kinds.split(" ").map((kind) => {
    const item = element("li", "", nameOf(kind));
    item.prepend(icon(kind));
    return item;
  }));
}

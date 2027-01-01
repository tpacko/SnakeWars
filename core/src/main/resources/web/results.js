// Everything about scores: the standings between rounds, the results of a match and the records.

const $ = (id) => document.getElementById(id);
const SVG = "http://www.w3.org/2000/svg";

export function element(tag, className = "", text = "") {
  const node = document.createElement(tag);
  node.className = className;
  node.textContent = text;
  return node;
}

/** A snake at rest, in the given colour. Marks a player wherever their name is shown. */
export function snakeMark(color, className = "") {
  const mark = document.createElementNS(SVG, "svg");
  mark.setAttribute("viewBox", "0 0 84 24");
  mark.setAttribute("aria-hidden", "true");
  mark.setAttribute("class", "mark " + className);
  mark.innerHTML = '<path pathLength="1" d="M4 12C14 2 24 2 32 12S52 22 60 12S74 4 80 8"/>';
  if (color) mark.style.color = color;
  return mark;
}

/** Arena units read as millimetres on a board 1.6 m wide. */
export const metres = (length) => (length / 1000).toFixed(1) + " m";
const some = (n, thing) => n + " " + thing + (n === 1 ? "" : "s");

// ---------------------------------------------------------------- between rounds

/** Every player's snake crawls from its old score to the new one, towards the finish line. */
export const TICK_BOX = '<svg class="box" viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="3" width="18" height="18" rx="5"/><path d="M7.5 12.5L11 16L17 8.5"/></svg>';
for (const input of document.querySelectorAll(".tick input")) input.insertAdjacentHTML("afterend", TICK_BOX);

export function readyMark(ready) {
  const mark = element("span", ready ? "is-ready on" : "is-ready");
  mark.innerHTML = TICK_BOX;
  mark.setAttribute("role", "img");
  mark.setAttribute("aria-label", ready ? "ready" : "not ready");
  return mark;
}

/** Shows the scores after a round, growing from those [before], or only who is ready if they are already there. */
export function showStandings(state, before) {
  const marks = new Map(state.players.map((p) => [String(p.id), p.online ? readyMark(p.ready) : element("span")]));
  if (!$("standings").hidden) {
    for (const row of $("standings").querySelectorAll("li")) row.lastChild.replaceWith(marks.get(row.dataset.id) ?? element("span"));
    return;
  }
  const survivor = state.players.find((p) => p.alive);
  $("standings").querySelector("h2").textContent = survivor ? survivor.name + " survives" : "Nobody survives";
  const place = (score) => Math.min(100, (score / state.target) * 100) + "%";
  const rows = [...state.players].sort((a, b) => b.score - a.score).map((p) => {
    const old = before.get(p.id) ?? 0;
    const row = element("li");
    const track = element("div", "track");
    const snake = element("div", "snake");
    snake.style.background = p.color;
    snake.style.width = place(old);
    track.append(snake);
    row.append(element("span", "name", p.name), track, element("span", "points", p.score), element("span", "gain", p.score > old ? "+" + (p.score - old) : ""), marks.get(String(p.id)));
    row.dataset.id = p.id;
    return { row, snake, width: place(p.score) };
  });
  $("standings").querySelector("ol").replaceChildren(...rows.map((r) => r.row));
  $("standings").hidden = false;
  $("standings").getBoundingClientRect(); // Lays out the old scores, so that the change is animated.
  for (const { snake, width } of rows) snake.style.width = width;
}

export function hideStandings() {
  $("standings").hidden = true;
}

// ---------------------------------------------------------------- after a match

const TITLES = {
  trapper: ["Trapper", (p) => "caught " + p.trapped],
  threader: ["Needle threader", (p) => some(p.gaps, "gap")],
  survivor: ["Survivor", (p) => "won " + some(p.roundsWon, "round")],
  moth: ["Moth", (p) => "flew into " + some(p.otherLines, "other")],
  magnet: ["Wall magnet", (p) => "hit " + some(p.walls, "wall")],
  knot: ["Knot maker", (p) => some(p.ownLine, "tangle")],
  early: ["Early bird", (p) => some(p.firstOut, "early exit")],
  hauler: ["Long hauler", (p) => "drew " + metres(p.drawn)],
};

const NUMBERS = [
  ["Rounds won", (p) => p.roundsWon],
  ["Others trapped", (p) => p.trapped],
  ["Gaps threaded", (p) => p.gaps],
  ["Hit a wall", (p) => p.walls],
  ["Hit own line", (p) => p.ownLine],
  ["Hit others", (p) => p.otherLines],
  ["First one out", (p) => p.firstOut],
  ["Metres drawn", (p) => (p.drawn / 1000).toFixed(1)],
];

let players = [];
let target = 0;

export function setResults(list) {
  players = [...list].sort((a, b) => b.score - a.score);
}

export function showResults(state, myId) {
  target = state.target;
  const winner = players.find((p) => p.id === state.winner);
  $("results-title").textContent = state.winner === myId ? "You win the match" : (winner?.name ?? "Nobody") + " wins the match";
  if (winner) $("results-title").prepend(snakeMark(winner.color, "new"));
  $("ranking").replaceChildren(...players.map((p) => {
    const [title, reason] = TITLES[p.title];
    const row = element("li");
    const who = element("div", "who");
    who.append(element("div", "name", p.name), element("div", "title", title + ": " + reason(p)));
    row.append(snakeMark(p.color), who, element("span", "points", p.score));
    return row;
  }));
  fillNumbers();
  drawChart();
}

function fillNumbers() {
  const table = element("table");
  const head = table.createTHead().insertRow();
  head.append(element("td"));
  for (const p of players) {
    const cell = element("th");
    cell.scope = "col";
    cell.append(snakeMark(p.color), element("div", "name", p.name));
    head.append(cell);
  }
  const body = table.createTBody();
  for (const [label, value] of NUMBERS) {
    const row = body.insertRow();
    const name = element("th", "", label);
    name.scope = "row";
    row.append(name, ...players.map((p) => element("td", "", value(p))));
  }
  $("numbers").replaceChildren(table);
}

for (const choice of document.querySelectorAll("[name=view]")) {
  choice.addEventListener("change", () => {
    $("chart").hidden = choice.value !== "chart";
    $("numbers").hidden = choice.value !== "numbers";
    drawChart();
  });
}
addEventListener("resize", () => drawChart());

function shape(tag, attributes, parent) {
  const node = document.createElementNS(SVG, tag);
  for (const [name, value] of Object.entries(attributes)) node.setAttribute(name, value);
  parent.append(node);
  return node;
}

const ruler = document.createElement("canvas").getContext("2d");
function widthOf(name) {
  ruler.font = "500 15px Fredoka, system-ui, sans-serif"; // As in style.css.
  return ruler.measureText(name).width;
}

/** The match as a line chart: rounds from left to right, points upwards. */
function drawChart() {
  const box = $("chart");
  const { clientWidth: width, clientHeight: height } = box;
  if (!width || !height || !players.length) return;
  const rounds = players[0].progress.length;
  const highest = Math.max(target, players[0].score);
  const area = { left: 28, right: width - 20 - Math.max(...players.map((p) => widthOf(p.name))), top: 12, bottom: height - 24 };
  const x = (round) => area.left + (round / rounds) * (area.right - area.left);
  const y = (score) => area.bottom - (score / highest) * (area.bottom - area.top);
  const scoreAfter = (p, round) => (round ? p.progress[round - 1] : 0);

  const chart = document.createElementNS(SVG, "svg");
  chart.setAttribute("viewBox", `0 0 ${width} ${height}`);
  chart.setAttribute("role", "img");
  chart.setAttribute("aria-label", "Score after each round. The same numbers are in the list and under All numbers.");

  const scoreStep = [1, 2, 5, 10, 20].find((step) => highest / step <= 4) ?? 50;
  for (let score = 0; score < target; score += scoreStep) {
    if (target - score < scoreStep / 2) continue; // Its label would run into the one of the finish line.
    shape("line", { class: "grid", x1: area.left, x2: area.right, y1: y(score), y2: y(score) }, chart);
    shape("text", { x: area.left - 8, y: y(score) + 4, "text-anchor": "end" }, chart).textContent = score;
  }
  shape("line", { class: "finish", x1: area.left, x2: area.right, y1: y(target), y2: y(target) }, chart);
  shape("text", { x: area.left - 8, y: y(target) + 4, "text-anchor": "end" }, chart).textContent = target;
  const roundStep = [1, 2, 5, 10, 20].find((step) => rounds / step <= 8) ?? 50;
  for (let round = roundStep; round <= rounds; round += roundStep) {
    shape("text", { x: x(round), y: height - 6, "text-anchor": "middle" }, chart).textContent = (round === roundStep ? "Round " : "") + round;
  }

  const ends = [];
  for (const p of [...players].reverse()) { // The winner is drawn last, on top.
    const points = Array.from({ length: rounds + 1 }, (_, round) => x(round) + " " + y(scoreAfter(p, round)));
    shape("path", { class: "score", pathLength: 1, d: "M" + points.join("L"), stroke: p.color }, chart);
    shape("circle", { class: "end", cx: x(rounds), cy: y(p.score), r: 5, fill: p.color }, chart);
    ends.push({ name: p.name, from: y(p.score), y: y(p.score) });
  }
  // Names at the ends of the lines, pushed apart where scores are close.
  ends.sort((a, b) => a.y - b.y);
  for (let i = 1; i < ends.length; i++) ends[i].y = Math.max(ends[i].y, ends[i - 1].y + 16);
  for (let i = ends.length - 1, limit = area.bottom; i >= 0; i--, limit -= 16) ends[i].y = Math.min(ends[i].y, limit);
  for (const end of ends) {
    if (Math.abs(end.y - end.from) > 3) shape("path", { class: "grid", d: `M${area.right + 7} ${end.from}L${area.right + 13} ${end.y}` }, chart);
    shape("text", { class: "name", x: area.right + 16, y: end.y + 5 }, chart).textContent = end.name;
  }

  const cursor = shape("line", { class: "cursor", y1: area.top, y2: area.bottom, visibility: "hidden" }, chart);
  const tip = element("div", "tip");
  tip.hidden = true;
  const point = (event) => {
    const across = event.clientX - box.getBoundingClientRect().left;
    const round = Math.min(rounds, Math.max(1, Math.round(((across - area.left) / (area.right - area.left)) * rounds)));
    cursor.setAttribute("x1", x(round));
    cursor.setAttribute("x2", x(round));
    cursor.setAttribute("visibility", "visible");
    tip.replaceChildren(element("div", "round", "After round " + round), ...[...players]
      .sort((a, b) => scoreAfter(b, round) - scoreAfter(a, round))
      .map((p) => {
        const row = element("div", "row");
        row.append(snakeMark(p.color), element("span", "name", p.name), element("span", "points", scoreAfter(p, round)));
        return row;
      }));
    tip.hidden = false;
    const left = x(round) + 12;
    tip.style.left = (left + tip.offsetWidth > width ? x(round) - 12 - tip.offsetWidth : left) + "px";
  };
  const leave = () => {
    cursor.setAttribute("visibility", "hidden");
    tip.hidden = true;
  };
  box.onpointermove = box.onpointerdown = point;
  box.onpointerleave = leave;
  box.replaceChildren(chart, tip);
}

// ---------------------------------------------------------------- all matches so far

const RECORDS = [
  ["Won", (p) => p.wins],
  ["Matches", (p) => p.matches],
  ["Rounds won", (p) => p.roundsWon],
  ["Others trapped", (p) => p.trapped],
  ["Gaps", (p) => p.gaps],
  ["Longest line", (p) => metres(p.longest)],
];

/** Fills the records table and returns whether there was anything to show. */
export async function loadRecords() {
  let list;
  try {
    list = (await (await fetch("/records")).json()).players;
  } catch {
    $("records-table").replaceChildren(element("p", "", "The records can't be read right now. Close this and try again."));
    return false;
  }
  if (!list.length) {
    $("records-table").replaceChildren(element("p", "", "Nothing here yet. Play a match to the end, and everyone's totals are kept on the host's device. It takes two people: beating the AI alone doesn't count."));
    return false;
  }
  const table = element("table");
  const head = table.createTHead().insertRow();
  head.append(...["Player", ...RECORDS.map(([label]) => label)].map((label) => {
    const cell = element("th", "", label);
    cell.scope = "col";
    return cell;
  }));
  const body = table.createTBody();
  for (const p of list) {
    const row = body.insertRow();
    const name = element("th", "", p.name);
    name.scope = "row";
    row.append(name, ...RECORDS.map(([, value]) => element("td", "", value(p))));
  }
  $("records-table").replaceChildren(table);
  return true;
}

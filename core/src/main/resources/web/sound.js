// Short chalkboard noises, made on the spot so there is nothing to download.
// Everyone sits in the same room with their own device, so what happens to others stays quiet. A TV plays it all.

let context = null;
let noise = null;

export const isMuted = () => localStorage.muted === "1";
export const setMuted = (muted) => { localStorage.muted = muted ? "1" : "0"; };

/** Browsers stay silent until the player has touched the page. Call on every tap: it is cheap. */
export function wake() {
  if (!window.AudioContext) return;
  context ??= new AudioContext();
  if (context.state === "suspended") context.resume();
}

function ready() {
  if (isMuted() || context?.state !== "running") return false;
  if (!noise) {
    noise = context.createBuffer(1, context.sampleRate, context.sampleRate);
    const samples = noise.getChannelData(0);
    for (let i = 0; i < samples.length; i++) samples[i] = Math.random() * 2 - 1;
  }
  return true;
}

function fade(at, length, volume) {
  const gain = context.createGain();
  gain.gain.setValueAtTime(volume, at);
  gain.gain.exponentialRampToValueAtTime(0.0001, at + length);
  gain.connect(context.destination);
  return gain;
}

/** Chalk touching the board: a short burst of noise around one pitch. */
function scratch(pitch, length, volume, delay = 0, endPitch = pitch) {
  const at = context.currentTime + delay;
  const source = context.createBufferSource();
  const filter = context.createBiquadFilter();
  source.buffer = noise;
  filter.type = "bandpass";
  filter.Q.value = 1.2;
  filter.frequency.setValueAtTime(pitch, at);
  filter.frequency.exponentialRampToValueAtTime(endPitch, at + length);
  source.connect(filter).connect(fade(at, length, volume));
  source.start(at, Math.random() * 0.5, length);
}

function tone(pitch, length, volume, delay = 0, endPitch = pitch, type = "triangle") {
  const at = context.currentTime + delay;
  const source = context.createOscillator();
  source.type = type;
  source.frequency.setValueAtTime(pitch, at);
  source.frequency.exponentialRampToValueAtTime(endPitch, at + length);
  source.connect(fade(at, length, volume));
  source.start(at);
  source.stop(at + length);
}

const SOUNDS = {
  count() { scratch(2400, 0.05, 0.25); tone(520, 0.07, 0.05); },
  go() { scratch(3200, 0.12, 0.3); tone(780, 0.16, 0.08); },
  wipe() { for (let i = 0; i < 3; i++) scratch(500, 0.26, 0.16, i * 0.26, 900); },
  /** I crashed. */
  crash() { tone(190, 0.32, 0.5, 0, 45, "sine"); scratch(1300, 0.22, 0.6, 0, 300); },
  /** Someone else did. */
  tap() { scratch(900, 0.08, 0.16); },
  point() { tone(660, 0.09, 0.1); tone(990, 0.12, 0.1, 0.07); },
  /** I got a power-up, or someone else's got me. */
  pick() { tone(440, 0.14, 0.14, 0, 880); scratch(2600, 0.06, 0.2); },
  blast() { scratch(900, 0.3, 0.5, 0, 200); tone(150, 0.24, 0.3, 0, 50, "sine"); },
  hit() { tone(420, 0.26, 0.16, 0, 170, "sawtooth"); },
  round() { [523, 659, 784].forEach((pitch, i) => tone(pitch, 0.2, 0.12, i * 0.09)); },
  match() { [523, 659, 784, 1047, 784, 1047].forEach((pitch, i) => tone(pitch, i === 5 ? 0.6 : 0.2, 0.15, i * 0.12)); },
};

export function play(name) {
  if (ready()) SOUNDS[name]();
}

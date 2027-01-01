"use strict";
const $ = (id) => document.getElementById(id);
const KEY = "nestle-token";

let token = localStorage.getItem(KEY) || "";
let session = 0; // bumped when the token is forgotten, so late answers are dropped
let plugs = [];
let plugsAnswered = false; // whether the backend has listed the plugs yet
let plugsFailed = false;
let plugRead = 0; // only the newest reading counts, and none that overlaps a command
let loading = 0;
let updated = null; // when the plugs were last read
let vacuum = null;
let vacuumChecked = false;
let readingVacuum = false;
let vacuumGeneration = 0; // a reading begun before a command is out of date
let picked = []; // rooms for the next clean, in the order tapped
let messageFromRead = false; // a good reading clears its own complaints, not a command's
const busy = new Set(); // plug ids, "all" and "vacuum"

class Failed extends Error {
  constructor(message, status) {
    super(message);
    this.status = status;
  }
}

// Commands are sent once: a repeat could undo a newer tap.
async function api(path, body) {
  const mine = session;
  let response, data;
  try {
    response = await fetch("v1/" + path, {
      method: body ? "POST" : "GET",
      headers: { Authorization: "Bearer " + token },
      body: body && JSON.stringify(body),
      signal: AbortSignal.timeout(60000),
    });
    data = await response.json().catch(() => ({}));
  } catch {
    response = null;
  }
  if (mine !== session) return new Promise(() => {}); // the token was forgotten meanwhile
  if (!response) throw new Failed("Can't reach the tablet. Check that Tailscale is on.");
  if (!response.ok) throw new Failed(data.error || "The request failed.", response.status);
  return data;
}

function say(text, fromRead = false) {
  messageFromRead = fromRead;
  $("message-text").textContent = text;
  $("message").hidden = !text;
}

function fail(error, fromRead) {
  if (error.status === 401) signOut();
  say(error.message, fromRead);
}

function signOut() {
  session++;
  token = "";
  localStorage.removeItem(KEY);
  plugs = [];
  picked = [];
  vacuum = updated = null;
  plugsAnswered = plugsFailed = vacuumChecked = readingVacuum = false;
  loading = 0;
  busy.clear();
  say("");
  render();
}

function element(tag, className, ...children) {
  const node = document.createElement(tag);
  node.className = className;
  node.append(...children);
  return node;
}

function icon(name) {
  const ns = "http://www.w3.org/2000/svg";
  const svg = document.createElementNS(ns, "svg");
  svg.setAttribute("aria-hidden", "true");
  const use = document.createElementNS(ns, "use");
  use.setAttribute("href", "#i-" + name);
  svg.append(use);
  return svg;
}

// Icons chosen on the tablet stay on the tablet, so go by the Tuya name.
const ICONS = [
  [/water.?heater|geyser|boiler/i, "water-heater"],
  [/heater/i, "heater"],
  [/starlink|router|wi-?fi/i, "wifi"],
  [/lamp|light/i, "lamp"],
  [/fan/i, "fan"],
  [/tv|television/i, "tv"],
  [/computer|laptop|monitor/i, "computer"],
];
const iconFor = (name) => (ICONS.find(([pattern]) => pattern.test(name)) || [null, "plug"])[1];

// Cards are kept and updated in place: rebuilding them would swallow a tap and drop the focus.
const cards = new Map();

// A square card like the app's: an icon, a ringed centre, the name and what it is doing.
function makeTile() {
  const button = element("button", "card", element("span", "chip"), element("span", "ring", element("span", "face")), element("span", "name"), element("span", "detail"));
  return button;
}

function fill(button, iconName, center, name, detail) {
  const [chip, ring, label, state] = button.children;
  if (button.dataset.icon !== iconName) {
    button.dataset.icon = iconName;
    chip.replaceChildren(icon(iconName));
  }
  const face = ring.firstChild;
  if (button.dataset.center !== center) {
    button.dataset.center = center;
    face.replaceChildren(center === "power" ? icon("power") : center === "spinner" ? element("span", "spinner") : center);
  }
  label.textContent = name;
  state.textContent = detail;
}

// Puts exactly these cards in the container, moving only what is out of place.
function place(container, wanted) {
  wanted.forEach((node, i) => {
    if (container.children[i] !== node) container.insertBefore(node, container.children[i] || null);
  });
  while (container.children.length > wanted.length) container.lastChild.remove();
}

function kept(key, make) {
  if (!cards.has(key)) cards.set(key, make());
  return cards.get(key);
}

function plugDetail(plug) {
  if (!plug.online) return "Offline";
  if (!plug.on) return "Off";
  return plug.powerWatts == null ? "On" : `On at ${Math.round(plug.powerWatts)} W`;
}

function plugTile(plug) {
  const button = kept("plug " + plug.id, makeTile);
  const working = busy.has(plug.id) || busy.has("all");
  fill(button, iconFor(plug.name), working ? "spinner" : "power", plug.name, plugDetail(plug));
  button.setAttribute("aria-pressed", plug.on && plug.online);
  button.setAttribute("aria-disabled", working); // not "disabled", which would drop the focus
  button.classList.toggle("dimmed", !plug.online);
  button.disabled = !plug.online;
  button.onclick = () => !busy.has(plug.id) && !busy.has("all") && setPlug(plug);
  return button;
}

const stateLabel = (v) => (v.reachable ? v.state[0].toUpperCase() + v.state.slice(1) : "Not reachable");
const charge = (v) => (v.reachable && v.battery != null ? v.battery : null);

// Opens the vacuum screen and switches nothing. It glows while the vacuum is out working.
function vacuumTile() {
  const button = kept("vacuum", makeTile);
  const level = charge(vacuum);
  fill(button, "vacuum", level === null ? "--" : level + "%", "Vacuum", stateLabel(vacuum));
  button.classList.toggle("lit", vacuum.reachable && ["cleaning", "returning"].includes(vacuum.state));
  button.classList.toggle("dimmed", !vacuum.reachable);
  button.onclick = () => {
    location.hash = "vacuum";
  };
  return button;
}

// The same wording as the tablet's totals panel.
function renderSummary() {
  $("summary").hidden = !plugs.length;
  if (!plugs.length) return;
  const online = plugs.filter((p) => p.online);
  const on = online.filter((p) => p.on);
  const reports = online.some((p) => p.powerWatts != null);
  $("total").textContent = reports ? Math.round(on.reduce((sum, p) => sum + (p.powerWatts || 0), 0)) : on.length;
  $("unit").textContent = reports ? " W" : ` of ${plugs.length}`;
  $("total-detail").textContent = !reports ? "plugs switched on"
    : !on.length ? "Everything is off"
    : plugs.length === 1 ? "being used now"
    : `being used by ${on.length} of ${plugs.length} plugs`;
  $("updated").textContent = updated ? "Updated " + time(updated) : "";
}

function render() {
  const inside = !!token;
  const onVacuum = inside && location.hash === "#vacuum";
  $("signin").hidden = inside;
  $("home").hidden = !inside || onVacuum;
  $("vacuum").hidden = !onVacuum;
  $("back").hidden = !onVacuum;
  $("refresh").hidden = !inside || onVacuum;
  $("refresh").disabled = loading > 0;
  $("title").textContent = onVacuum ? "Vacuum" : "Nestle";

  // Say why there is nothing to show, rather than showing nothing.
  $("status").textContent = plugs.length ? ""
    : plugsAnswered ? "No plugs yet. Add one in the Tuya app."
    : plugsFailed ? "Not connected"
    : "Connecting…";
  renderSummary();
  const online = plugs.filter((p) => p.online);
  $("all").hidden = plugs.length < 2; // with one plug its card already does this
  $("all-on").disabled = $("all-off").disabled = !online.length || busy.size > 0;
  place($("plugs"), [...plugs.map(plugTile), ...(vacuum ? [vacuumTile()] : [])]);
  renderVacuum();
}

function roomCard(room, choosing) {
  const button = kept("room " + room.id, () => element("button", "card room"));
  const order = picked.indexOf(room.id) + 1;
  button.textContent = order && picked.length > 1 ? `${order}. ${room.name}` : room.name;
  button.setAttribute("aria-pressed", order > 0);
  button.disabled = !choosing;
  button.classList.toggle("dimmed", !choosing);
  button.onclick = () => {
    picked = order ? picked.filter((id) => id !== room.id) : [...picked, room.id];
    renderVacuum();
  };
  return button;
}

// The same rules as the tablet app.
function renderVacuum() {
  $("controls").hidden = !vacuum;
  $("vacuum-status").textContent = vacuum ? ""
    : vacuumChecked ? "No vacuum is set up on the backend."
    : "Checking the vacuum…";
  if (!vacuum) return;
  const { reachable, state, rooms = [] } = vacuum;
  const level = charge(vacuum);
  $("battery").hidden = level === null;
  $("battery-value").textContent = level;
  $("vacuum-state").textContent = stateLabel(vacuum);
  $("vacuum-error").textContent = (!reachable && vacuum.error) || "";

  const working = busy.has("vacuum");
  const choosing = reachable && !working && state !== "cleaning" && state !== "paused";
  $("rooms-hint").textContent = !rooms.length ? ""
    : state === "cleaning" ? "Rooms can be picked after this clean."
    : state === "paused" ? "Start resumes this clean."
    : picked.length ? "Cleans these rooms, in the order picked."
    : "Whole home. Tap rooms to clean only those.";
  place($("rooms"), rooms.map((room) => roomCard(room, choosing)));

  const allowed = {
    start: state !== "cleaning",
    pause: ["cleaning", "returning", "busy"].includes(state),
    dock: state !== "docked" && state !== "returning",
  };
  const doing = { start: "cleaning", pause: "paused", dock: "returning" };
  for (const button of document.querySelectorAll("[data-action]")) {
    const action = button.dataset.action;
    const lit = reachable && state === doing[action];
    button.disabled = working || !reachable || !allowed[action];
    button.classList.toggle("lit", lit);
    // What is happening now stays bright even though pressing it again would do nothing.
    button.classList.toggle("dimmed", button.disabled && !lit);
  }
}

const time = (date) => date.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });

// The colour of the sky follows the time of day, as on the tablet.
function tick() {
  const hour = new Date().getHours();
  document.documentElement.dataset.part = hour >= 5 && hour < 12 ? "morning"
    : hour >= 12 && hour < 17 ? "afternoon"
    : hour >= 17 && hour < 21 ? "evening"
    : "night";
}

function showVacuum(data) {
  vacuum = data.configured ? data : null;
  const rooms = (vacuum && vacuum.rooms) || [];
  if (rooms.length) picked = picked.filter((id) => rooms.some((r) => r.id === id));
}

async function readPlugs(force) {
  if (!token) return;
  const mine = ++plugRead;
  loading++;
  render();
  try {
    const data = await api("devices" + (force ? "?refresh=true" : ""));
    if (mine === plugRead) {
      plugs = data.devices;
      plugsAnswered = true;
      updated = new Date();
      if (data.warning) say(data.warning, true);
      else if (messageFromRead) say("");
    }
  } catch (error) {
    plugsFailed = true;
    // After a failed switch its own message stays.
    if (error.status === 401 || messageFromRead || $("message").hidden) fail(error, true);
  }
  loading = Math.max(0, loading - 1);
  render();
}

async function readVacuum() {
  if (!token || readingVacuum || busy.has("vacuum")) return;
  readingVacuum = true;
  const generation = vacuumGeneration;
  try {
    const data = await api("vacuum");
    if (generation === vacuumGeneration) {
      showVacuum(data);
      vacuumChecked = true;
    }
  } catch (error) {
    if (error.status === 401) return fail(error);
    if (vacuum) vacuum = { ...vacuum, reachable: false, error: error.message };
  }
  readingVacuum = false;
  render();
}

async function command(key, work) {
  busy.add(key);
  plugRead++;
  say("");
  render();
  let failed = false;
  try {
    await work();
  } catch (error) {
    failed = true;
    fail(error);
  }
  busy.delete(key);
  plugRead++;
  render();
  // The switch may or may not have happened, so ask.
  if (failed && key !== "vacuum") readPlugs(true);
}

function setPlug(plug) {
  command(plug.id, async () => {
    const now = await api(`devices/${encodeURIComponent(plug.id)}/power`, { on: !plug.on });
    plugs = plugs.map((p) => (p.id === now.id ? now : p));
  });
}

// One tap away from a heater or the internet, so ask first.
function setAll(on) {
  if (!confirm(on ? "Switch every plug on?" : "Switch every plug off?")) return;
  command("all", async () => {
    const { results } = await api("power", { on });
    const refused = results.filter((r) => !r.ok).length;
    plugs = (await api("devices")).devices;
    if (refused) say(`${refused} of ${results.length} plugs did not switch.`);
  });
}

function vacuumCommand(action) {
  vacuumGeneration++;
  command("vacuum", async () => {
    const rooms = action === "start" ? picked : [];
    showVacuum(await api("vacuum", { action, rooms }));
    if (action === "start") picked = [];
  });
}

function readAll(force) {
  readPlugs(force);
  readVacuum();
}

$("signin").onsubmit = (event) => {
  event.preventDefault();
  const entered = $("token").value.trim();
  // Anything else cannot be sent, and would look like the tablet being unreachable.
  if (!/^[!-~]+$/.test(entered)) return say("That doesn't look like the token. Copy it again.");
  token = entered;
  $("token").value = "";
  localStorage.setItem(KEY, token);
  say("");
  render();
  readAll();
};
// Getting the token onto a phone again is a nuisance, so one stray tap must not lose it.
$("signout").onclick = () => confirm("Forget the token on this phone?") && signOut();
$("dismiss").onclick = () => say("");
$("back").onclick = () => {
  location.hash = "";
};
// A screen of its own in the address, so the phone's back gesture works.
window.onhashchange = () => {
  render();
  scrollTo(0, 0);
};
$("refresh").onclick = () => readAll(true);
$("all-on").onclick = () => setAll(true);
$("all-off").onclick = () => setAll(false);
for (const button of document.querySelectorAll("[data-action]")) {
  button.onclick = () => vacuumCommand(button.dataset.action);
}

// Plug reads use Tuya's monthly allowance, so they are slow; the vacuum is local and free.
const visible = () => document.visibilityState === "visible";
setInterval(() => visible() && readPlugs(), 5 * 60000);
setInterval(() => visible() && readVacuum(), 5000);
document.addEventListener("visibilitychange", () => visible() && readAll());

tick();
setInterval(tick, 60000);
render();
readAll();

const hints = ["今天营业额多少", "今天订单概览", "待接单有多少"];

const state = {
  token: "",
  sessionId: "",
  label: "",
  busy: false
};

const login = document.querySelector("#login");
const thread = document.querySelector("#thread");
const hintBox = document.querySelector("#hints");
const input = document.querySelector("#input");
const sendBtn = document.querySelector("#send");

document.querySelector("#composer").addEventListener("submit", (event) => {
  event.preventDefault();
  ask(input.value);
});

restore();
loadHealth();

function storageKey() {
  return "sky-agent:admin";
}

function restore() {
  state.token = sessionStorage.getItem(storageKey()) || "";
  state.sessionId = sessionStorage.getItem(storageKey() + ":session") || "";
  state.label = sessionStorage.getItem(storageKey() + ":label") || "";
  renderLogin();
  renderHints();
  thread.replaceChildren();
  addBot("我是商家助手。这一版只读，可以查营业额和订单，不能代为接单、拒单或派送。");
  input.placeholder = state.token ? "输入问题" : "先登录，再提问";
}

function renderHints() {
  hintBox.replaceChildren();
  hints.forEach((text) => {
    const button = document.createElement("button");
    button.type = "button";
    button.textContent = text;
    button.addEventListener("click", () => ask(text));
    hintBox.appendChild(button);
  });
}

function renderLogin() {
  login.replaceChildren();
  const info = document.createElement("p");
  if (state.token) {
    info.innerHTML = "已登录 <strong></strong>";
    info.querySelector("strong").textContent = state.label || "已登录";
    const button = document.createElement("button");
    button.type = "button";
    button.textContent = "退出";
    button.addEventListener("click", logout);
    login.append(info, button);
    return;
  }
  info.textContent = "使用苍穹外卖员工账号登录。";
  const form = document.createElement("form");
  form.className = "fields";
  const username = document.createElement("input");
  username.placeholder = "账号";
  username.autocomplete = "username";
  username.value = "admin";
  const password = document.createElement("input");
  password.placeholder = "密码";
  password.type = "password";
  password.autocomplete = "current-password";
  const button = document.createElement("button");
  button.type = "submit";
  button.textContent = "登录";
  form.append(username, password, button);
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    adminLogin(username.value, password.value, button);
  });
  login.append(info, form);
}

async function adminLogin(username, password, button) {
  button.disabled = true;
  try {
    const data = await postJson("/agent/dev/admin-token", { username, password });
    saveLogin(data.token, data.name || username);
  } catch (error) {
    addBot(error.message);
  } finally {
    button.disabled = false;
  }
}

function saveLogin(token, label) {
  state.token = token;
  state.label = label;
  sessionStorage.setItem(storageKey(), token);
  sessionStorage.setItem(storageKey() + ":label", label);
  renderLogin();
  input.placeholder = "输入问题";
  addBot("登录成功。身份来自服务端校验的令牌。");
}

function logout() {
  sessionStorage.removeItem(storageKey());
  sessionStorage.removeItem(storageKey() + ":label");
  sessionStorage.removeItem(storageKey() + ":session");
  state.token = "";
  state.sessionId = "";
  state.label = "";
  renderLogin();
  input.placeholder = "先登录，再提问";
}

async function ask(text) {
  const message = (text || "").trim();
  if (!message || state.busy) {
    return;
  }
  if (!state.token) {
    addBot("请先登录。");
    return;
  }
  input.value = "";
  addMe(message);
  state.busy = true;
  sendBtn.disabled = true;
  const pending = addBot("正在查询…");
  try {
    const response = await fetch("/agent/admin/chat", {
      method: "POST",
      headers: {
        "Content-Type": "application/json; charset=utf-8",
        "token": state.token
      },
      body: JSON.stringify({ message, sessionId: state.sessionId || undefined })
    });
    const payload = await response.json();
    if (!response.ok || payload.code !== 1) {
      pending.textContent = payload.msg || "请求失败";
      return;
    }
    const data = payload.data || {};
    state.sessionId = data.sessionId || state.sessionId;
    if (state.sessionId) {
      sessionStorage.setItem(storageKey() + ":session", state.sessionId);
    }
    pending.textContent = data.answer || "没有得到回答";
  } catch (error) {
    pending.textContent = "助手暂时连不上。请确认 8090 已启动。";
  } finally {
    state.busy = false;
    sendBtn.disabled = false;
    thread.scrollTop = thread.scrollHeight;
  }
}

async function postJson(url, body) {
  const response = await fetch(url, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body)
  });
  const payload = await response.json().catch(() => ({ msg: "登录失败" }));
  if (!response.ok || payload.code !== 1) {
    throw new Error(payload.msg || "登录失败");
  }
  if (!payload.data || !payload.data.token) {
    throw new Error("没有拿到令牌");
  }
  return payload.data;
}

function addMe(text) {
  const node = document.createElement("div");
  node.className = "bubble me";
  node.textContent = text;
  thread.appendChild(node);
  thread.scrollTop = thread.scrollHeight;
  return node;
}

function addBot(text) {
  const node = document.createElement("div");
  node.className = "bubble bot";
  node.textContent = text;
  thread.appendChild(node);
  thread.scrollTop = thread.scrollHeight;
  return node;
}

async function loadHealth() {
  const node = document.querySelector("#health");
  try {
    const payload = await fetch("/agent/health").then((res) => res.json());
    const down = payload.downstream !== "UP";
    node.textContent = down ? "助手已启动，业务系统未连通" : "助手和业务系统都已连通";
    node.className = "health " + (down ? "bad" : "ok");
  } catch (error) {
    node.textContent = "助手未启动";
    node.className = "health bad";
  }
}

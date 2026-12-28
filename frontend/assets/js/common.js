/* 通用组件：顶部细条、侧边栏（对齐 Figma 高保真原型）、标签、状态、弹窗 */
(function () {
  'use strict';

  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  // 演示账号与 Figma 高保真中的姓名标签对应；真实账号原样显示
  var DISPLAY_NAMES = { lin123: '林同学', chen456: '陈同学', zhou789: '周同学', student_lin: '林同学' };
  function displayName(username) { return DISPLAY_NAMES[username] || username || ''; }

  // 侧边栏按 Figma 高保真：首页/仓库列表、我的仓库、对话记录；管理员显示「管理员入口」
  var NAV = [
    { href: 'index.html', label: '发现公开仓库', icon: '◈', key: 'home' },
    { href: 'index.html?tab=mine', label: '我的仓库', icon: '▤', key: 'mine' },
    { href: 'conversations.html', label: '对话记录', icon: '✦', key: 'conversations' }
  ];

  function topbarHtml(me) {
    var userHtml = me
      ? '<div class="user-chip"><span class="avatar">' + esc(me.username.charAt(0).toUpperCase()) + '</span>' +
        '<span>' + (me.role === 'ADMIN' ? '管理员 · ' : '学生 · ') + esc(me.username) + '</span>' +
        '<button class="logout-btn" id="logout-btn" title="退出登录">退出</button></div>'
      : '<div class="user-chip"><a href="login.html">登录</a></div>';
    return '<header class="topbar"><div class="topbar-inner">' +
      '<a class="logo" href="index.html"><span class="logo-icon">▲</span> CourseNest ' +
      '<span class="logo-sub">课程协作学习空间</span></a>' + userHtml + '</div></header>';
  }

  function sidebarHtml(active, me) {
    var params = new URLSearchParams(window.location.search);
    var isMineTab = params.get('tab') === 'mine';
    var links = NAV.map(function (n) {
      var on = false;
      if (n.key === 'home') { on = active === 'index.html' && !isMineTab; }
      else if (n.key === 'mine') { on = active === 'index.html' && isMineTab; }
      else { on = active === n.href.split('?')[0]; }
      return '<a class="side-link' + (on ? ' active' : '') + '" href="' + n.href + '">' +
        '<span class="side-icon">' + n.icon + '</span>' + n.label + '</a>';
    }).join('');
    var createBtn = '<a class="btn btn-primary side-create" href="index.html?create=1">+ 创建仓库</a>';
    var adminEntry = me && me.role === 'ADMIN'
      ? '<div class="side-link" title="公开课程管理由成员 A 实现"><span class="side-icon">⚙</span>管理员入口</div>'
      : '';
    return '<div class="side-title">我的学习空间</div><nav class="side-nav">' + links + '</nav>' +
      '<div class="side-divider"></div>' + createBtn + adminEntry +
      '<div class="side-foot"><strong>CourseNest</strong>课程仓库 · v0.1</div>';
  }

  // 渲染顶部细条与左侧侧边栏；异步刷新当前用户
  function renderShell(active) {
    var shell = document.getElementById('shell');
    var sidebar = document.getElementById('sidebar');
    if (shell) { shell.innerHTML = topbarHtml(null); }
    if (sidebar) { sidebar.innerHTML = sidebarHtml(active, null); }
    if (window.API && API.getCurrentUser) {
      API.getCurrentUser().then(function (me) {
        if (shell) { shell.innerHTML = topbarHtml(me); }
        if (sidebar) { sidebar.innerHTML = sidebarHtml(active, me); }
        bindLogout();
      }).catch(function () {
        window.location.href = 'login.html';
      });
    }
  }

  function bindLogout() {
    var btn = document.getElementById('logout-btn');
    if (btn && window.API && API.logout) {
      btn.addEventListener('click', function () {
        API.logout().then(function () { window.location.href = 'login.html'; });
      });
    }
  }

  function visibilityBadge(v) {
    if (v === 'PUBLIC') {
      return '<span class="badge badge-public"><span class="dot"></span>公开</span>';
    }
    return '<span class="badge badge-private"><span class="dot"></span>私密</span>';
  }

  var STATUS_MAP = {
    PENDING:  { cls: 'status-pending',    text: '待解析' },
    PARSING:  { cls: 'status-processing', text: '解析中' },
    SUCCESS:  { cls: 'status-done',       text: '解析完成' },
    FAILED:   { cls: 'status-failed',     text: '解析失败' }
  };

  function statusBadge(status) {
    var s = STATUS_MAP[status] || STATUS_MAP.PENDING;
    return '<span class="status ' + s.cls + '"><span class="dot"></span>' + s.text + '</span>';
  }

  function parseFlowHtml() {
    return '<div class="parse-flow">待解析 → 解析中 → 解析完成<br><span>↘ 解析失败</span></div>';
  }

  function confirmDialog(title, message, confirmText, danger) {
    return new Promise(function (resolve) {
      var mask = document.createElement('div');
      mask.className = 'modal-mask';
      mask.innerHTML = '<div class="modal"><h3>' + esc(title) + '</h3><p>' + esc(message) + '</p>' +
        '<div class="modal-actions"><button class="btn btn-ghost" data-act="cancel">取消</button>' +
        '<button class="btn ' + (danger ? 'btn-danger' : 'btn-primary') + '" data-act="ok">' +
        esc(confirmText || '确认') + '</button></div></div>';
      document.body.appendChild(mask);
      mask.addEventListener('click', function (e) {
        var act = e.target.getAttribute('data-act');
        if (!act) { return; }
        document.body.removeChild(mask);
        resolve(act === 'ok');
      });
    });
  }

  function goError(type) { window.location.href = 'error.html?type=' + encodeURIComponent(type); }

  window.UI = {
    esc: esc,
    displayName: displayName,
    renderShell: renderShell,
    renderTopbar: renderShell,
    bindLogout: bindLogout,
    visibilityBadge: visibilityBadge,
    statusBadge: statusBadge,
    parseFlowHtml: parseFlowHtml,
    confirmDialog: confirmDialog,
    goError: goError
  };
})();

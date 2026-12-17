/* 通用组件：顶部导航、可见性标签、状态标签、弹窗 */
(function () {
  'use strict';

  function esc(s) {
    return String(s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  var NAV = [
    { href: 'index.html', label: '仓库首页' },
    { href: 'upload.html', label: '上传资料' },
    { href: 'ai-chat.html', label: 'AI 问答' },
    { href: 'mistakes.html', label: '错题复盘' }
  ];

  // 渲染顶部导航，active 为当前页面文件名；用户名与头像按当前登录用户动态显示
  function renderTopbar(active, me) {
    var links = NAV.map(function (n) {
      var isActive = n.href === active;
      return '<a href="' + n.href + '"' + (isActive ? ' class="active"' : '') + '>' + n.label + '</a>';
    }).join('');
    var name = me && me.displayName ? me.displayName : '未登录';
    var initial = name.charAt(0);
    var userHtml = me
      ? '<div class="user-chip"><span class="avatar">' + esc(initial) + '</span>' +
        '<span>' + esc(name) + '</span><button class="logout-btn" id="logout-btn" title="退出登录">退出</button></div>'
      : '<div class="user-chip"><a href="login.html">登录 / 注册</a></div>';
    // 未显式传入用户时，异步获取当前用户后自动刷新顶部栏并绑定退出按钮
    if (!me && window.API && API.getCurrentUser) {
      API.getCurrentUser().then(function (u) {
        var cur = document.querySelector('.topbar');
        if (cur) {
          cur.outerHTML = renderTopbar(active, u);
          bindLogout();
        }
      }).catch(function () { /* 未登录：保留“登录 / 注册”入口 */ });
    }
    return '<header class="topbar"><div class="topbar-inner">' +
      '<a class="logo" href="index.html"><span class="logo-icon">AI</span> 校园学习工具</a>' +
      '<nav class="nav-links">' + links + '</nav>' + userHtml +
      '</div></header>';
  }

  // 绑定退出登录按钮
  function bindLogout() {
    var btn = document.getElementById('logout-btn');
    if (btn && window.API && API.logout) {
      btn.addEventListener('click', function () {
        API.logout().then(function () { window.location.href = 'login.html'; });
      });
    }
  }

  // 对齐数据字典 course_repositories.visibility: PUBLIC / PRIVATE
  function visibilityBadge(v) {
    if (v === 'PUBLIC') {
      return '<span class="badge badge-public"><span class="dot"></span>公开</span>';
    }
    return '<span class="badge badge-private"><span class="dot"></span>私密</span>';
  }

  // 对齐数据字典 repository_contents.parse_status: PENDING / PARSING / SUCCESS / FAILED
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

  // 确认弹窗：返回 Promise<boolean>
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
    renderTopbar: renderTopbar,
    bindLogout: bindLogout,
    visibilityBadge: visibilityBadge,
    statusBadge: statusBadge,
    confirmDialog: confirmDialog,
    goError: goError
  };
})();

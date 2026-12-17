/* 预留接口层：页面只调用本模块，不直接引用 mock 数据 */
/* 接口路径对齐 CourseNest 后端；后端未完成的接口在 MOCK 模式下用演示数据模拟 */
(function () {
  'use strict';

  var API_BASE = '/api';
  // true = 使用演示数据（当前默认，保证无后端也能演示）
  // false = 调用真实后端；后端启动后改为 false 即可联调
  var MOCK = true;

  var DB = window.MOCK;

  function delay(ms) { return new Promise(function (resolve) { setTimeout(resolve, ms); }); }

  function userDisplay(id) {
    var u = DB.users[id];
    return u ? u.displayName : '未知用户';
  }

  function clone(o) { return JSON.parse(JSON.stringify(o)); }

  // GET /api/auth/me
  function getCurrentUser() {
    if (!MOCK) {
      return fetch(API_BASE + '/auth/me', { credentials: 'same-origin' }).then(function (r) {
        if (!r.ok) { throw { type: 'unauthorized', message: '请先登录' }; }
        return r.json();
      });
    }
    return delay(80).then(function () {
      var u = DB.users[DB.currentUserId];
      return { id: u.id, username: u.username, global_role: u.global_role, displayName: u.displayName };
    });
  }

  // POST /api/auth/login（后端已实现；mock 模式按用户名切换到对应演示用户）
  function login(username, password) {
    if (!MOCK) {
      return fetch(API_BASE + '/auth/csrf', { credentials: 'same-origin' })
        .then(function (r) { return r.json(); })
        .then(function (csrf) {
          return fetch(API_BASE + '/auth/login', {
            method: 'POST',
            credentials: 'same-origin',
            headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': csrf.token || csrf.csrfToken || '' },
            body: JSON.stringify({ username: username, password: password })
          });
        })
        .then(function (r) {
          if (!r.ok) { throw { type: 'auth-failed', message: '用户名或密码错误' }; }
          return r.json();
        });
    }
    return delay(120).then(function () {
      var found = null;
      Object.keys(DB.users).forEach(function (k) {
        if (DB.users[k].username === username) { found = DB.users[k]; }
      });
      if (!found || !password) { throw { type: 'auth-failed', message: '用户名或密码错误' }; }
      DB.currentUserId = found.id;
      return { id: found.id, username: found.username, global_role: found.global_role, displayName: found.displayName };
    });
  }

  // POST /api/auth/register（后端已实现；mock 模式仅演示，新增一个学生用户）
  function register(username, password, displayName) {
    if (!MOCK) {
      return fetch(API_BASE + '/auth/csrf', { credentials: 'same-origin' })
        .then(function (r) { return r.json(); })
        .then(function (csrf) {
          return fetch(API_BASE + '/auth/register', {
            method: 'POST',
            credentials: 'same-origin',
            headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': csrf.token || csrf.csrfToken || '' },
            body: JSON.stringify({ username: username, password: password, displayName: displayName })
          });
        })
        .then(function (r) {
          if (!r.ok) { return r.json().then(function (e) { throw { type: 'register-failed', message: e.message || '注册失败' }; }); }
          return r.json();
        });
    }
    return delay(120).then(function () {
      var exists = Object.keys(DB.users).some(function (k) { return DB.users[k].username === username; });
      if (exists) { throw { type: 'register-failed', message: '用户名已存在' }; }
      var newId = Math.max.apply(null, Object.keys(DB.users).map(Number)) + 1;
      DB.users[String(newId)] = {
        id: newId, username: username, global_role: 'STUDENT', status: 'ACTIVE',
        displayName: displayName || username
      };
      DB.currentUserId = newId;
      return { id: newId, username: username, global_role: 'STUDENT', displayName: displayName || username };
    });
  }

  // POST /api/auth/logout（后端已实现）
  function logout() {
    if (!MOCK) {
      return fetch(API_BASE + '/auth/logout', { method: 'POST', credentials: 'same-origin' })
        .then(function () { return { ok: true }; });
    }
    return delay(60).then(function () { return { ok: true }; });
  }

  // GET /api/repositories?keyword=
  function getRepos(keyword) {
    if (!MOCK) {
      var q = keyword ? '?keyword=' + encodeURIComponent(keyword) : '';
      return fetch(API_BASE + '/repositories' + q, { credentials: 'same-origin' }).then(function (r) {
        if (!r.ok) { throw { type: 'error', message: '加载失败' }; }
        return r.json();
      });
    }
    return delay(120).then(function () {
      var me = DB.users[DB.currentUserId];
      var kw = (keyword || '').trim().toLowerCase();
      return DB.repositories.filter(function (r) {
        if (r.deleted_at) { return false; }
        var visible = r.visibility === 'PUBLIC' || r.owner_id === me.id;
        if (!visible) { return false; }
        if (kw && !(r.name.toLowerCase().indexOf(kw) >= 0 || r.course_code.toLowerCase().indexOf(kw) >= 0)) { return false; }
        return true;
      }).map(function (r) {
        var o = clone(r);
        o.ownerName = userDisplay(r.owner_id);
        o.contentCount = DB.contents.filter(function (c) { return c.repository_id === r.id && !c.deleted_at; }).length;
        return o;
      });
    });
  }

  // GET /api/repositories/{id}；越权与不存在统一 404，报文一致
  function getRepo(id) {
    if (!MOCK) {
      return fetch(API_BASE + '/repositories/' + encodeURIComponent(id), { credentials: 'same-origin' }).then(function (r) {
        if (r.status === 404) { throw { type: 'not-found', status: 404, message: '无法访问该仓库，或该仓库不存在' }; }
        if (!r.ok) { throw { type: 'error', message: '加载失败' }; }
        return r.json();
      });
    }
    return delay(100).then(function () {
      var repo = DB.repositories.find(function (r) { return String(r.id) === String(id); });
      var me = DB.users[DB.currentUserId];
      // 不存在、已删除、私密且非所有者：统一 404
      if (!repo || repo.deleted_at || (repo.visibility === 'PRIVATE' && repo.owner_id !== me.id)) {
        throw { type: 'not-found', status: 404, message: '无法访问该仓库，或该仓库不存在' };
      }
      var o = clone(repo);
      o.ownerName = userDisplay(repo.owner_id);
      return o;
    });
  }

  // 内容列表（后端 content 模块尚未实现，当前用 mock）
  function getContents(repoId) {
    return delay(100).then(function () {
      return DB.contents.filter(function (c) {
        return String(c.repository_id) === String(repoId) && !c.deleted_at;
      }).map(function (c) {
        var o = clone(c);
        o.authorName = userDisplay(c.author_id);
        return o;
      });
    });
  }

  // 课程编号唯一性检查（数据字典：仅未删除仓库参与查重）
  function checkCourseCode(code) {
    return delay(90).then(function () {
      var normalized = String(code).trim().toUpperCase();
      var exists = DB.repositories.some(function (r) {
        return !r.deleted_at && r.active_course_code_key === normalized;
      });
      return { available: !exists, message: exists ? '该编号不可用' : '该编号可用' };
    });
  }

  // 可见性切换（后端尚未实现，当前用 mock；仅所有者可操作）
  function switchVisibility(id, visibility) {
    return delay(120).then(function () {
      var repo = DB.repositories.find(function (r) { return String(r.id) === String(id); });
      if (repo) {
        repo.visibility = visibility;
        repo.active_course_code_key = visibility === 'PRIVATE' && repo.visibility === 'PRIVATE' ? null : repo.active_course_code_key;
      }
      return { ok: true, visibility: visibility };
    });
  }

  // 文件上传（后端尚未实现，当前用 mock；单文件失败不阻塞）
  function uploadFiles(files) {
    return delay(200).then(function () {
      return files.map(function (f) {
        var failed = /损坏|broken|error/i.test(f.name);
        return {
          original_name: f.name,
          parse_status: failed ? 'FAILED' : 'SUCCESS',
          message: failed ? '解析失败，可重试' : '解析完成'
        };
      });
    });
  }

  // AI 问答（后端尚未实现，当前用 mock；引用 document_chunks）
  function askAI(question, repoId) {
    return delay(400).then(function () {
      if (/超时|timeout/i.test(question)) {
        throw { type: 'timeout', message: 'AI 服务超时，问题已保留' };
      }
      if (/洛必达|导数|极限/.test(question)) {
        var chunks = DB.chunks.filter(function (c) {
          var content = DB.contents.find(function (x) { return x.id === c.content_id; });
          return content && String(content.repository_id) === String(repoId);
        });
        return {
          answer: '根据仓库资料，洛必达法则适用于 0/0 型与 ∞/∞ 型未定式，使用时需满足函数可导且分母导数不为零的条件。',
          citations: chunks.map(function (c) {
            var content = DB.contents.find(function (x) { return x.id === c.content_id; });
            return { file: content.title, uploader: userDisplay(content.author_id), location: c.location_label };
          }),
          covered: true
        };
      }
      return { answer: '当前资料未涉及该问题，不引用其他仓库内容。', citations: [], covered: false };
    });
  }

  // 错题与复盘（后端 learning_record 尚未实现，当前用 mock）
  function getMistakes(repoId) {
    return delay(90).then(function () {
      var me = DB.users[DB.currentUserId];
      return DB.learning_records.filter(function (x) {
        return x.user_id === me.id && (!repoId || String(x.repository_id) === String(repoId));
      }).map(function (x) {
        var o = clone(x);
        var repo = DB.repositories.find(function (r) { return r.id === x.repository_id; });
        o.repoName = repo ? repo.name : '未知仓库';
        return o;
      });
    });
  }

  function addMistake(data) {
    return delay(100).then(function () {
      var me = DB.users[DB.currentUserId];
      var id = Math.max.apply(null, [0].concat(DB.learning_records.map(function (x) { return x.id; }))) + 1;
      var rec = {
        id: id, user_id: me.id, repository_id: Number(data.repository_id),
        knowledge_point: data.knowledge_point, question: data.question,
        reason: data.reason || '', reviewed: false,
        created_at: new Date().toISOString().slice(0, 19).replace('T', ' ')
      };
      DB.learning_records.unshift(rec);
      return clone(rec);
    });
  }

  function markReviewed(id, reviewed) {
    return delay(80).then(function () {
      var rec = DB.learning_records.find(function (x) { return String(x.id) === String(id); });
      if (rec) { rec.reviewed = !!reviewed; }
      return { ok: true, reviewed: !!reviewed };
    });
  }

  window.API = {
    MOCK: MOCK,
    getCurrentUser: getCurrentUser,
    login: login,
    register: register,
    logout: logout,
    getRepos: getRepos,
    getRepo: getRepo,
    getContents: getContents,
    checkCourseCode: checkCourseCode,
    switchVisibility: switchVisibility,
    uploadFiles: uploadFiles,
    askAI: askAI,
    getMistakes: getMistakes,
    addMistake: addMistake,
    markReviewed: markReviewed
  };
})();

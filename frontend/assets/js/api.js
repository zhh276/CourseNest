/* CourseNest 前端接口层：对齐 dev 后端真实 API */
/* 页面只调用本模块；MOCK=true 用演示数据，MOCK=false 调真实后端，返回结构完全一致 */
(function () {
  'use strict';

  var API_BASE = '/api';
  var MOCK = false;
  var DB = window.MOCK;

  function delay(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function clone(o) { return JSON.parse(JSON.stringify(o)); }
  function now() { return new Date().toISOString().slice(0, 19); }

  function queryString(params) {
    var pairs = [];
    Object.keys(params || {}).forEach(function (key) {
      var value = params[key];
      if (value !== undefined && value !== null && value !== '') {
        pairs.push(encodeURIComponent(key) + '=' + encodeURIComponent(value));
      }
    });
    return pairs.length ? '?' + pairs.join('&') : '';
  }

  /* ---------- 真实后端请求 ---------- */
  function request(path, options) {
    options = options || {};
    return fetch(API_BASE + path, Object.assign({ credentials: 'same-origin' }, options))
      .then(function (r) {
        return r.text().then(function (text) {
          var body = null;
          try { body = text ? JSON.parse(text) : null; } catch (e) { body = null; }
          if (r.status === 401) {
            var authCode = body && body.code;
            if (authCode === 'USER_NOT_FOUND') {
              throw {
                type: 'user-not-found',
                status: 401,
                code: authCode,
                message: (body && body.message) || '请先注册'
              };
            }
            if (authCode === 'INVALID_CREDENTIALS') {
              throw {
                type: 'auth-failed',
                status: 401,
                code: authCode,
                message: (body && body.message) || '账号或密码错误'
              };
            }
            throw {
              type: 'unauthorized',
              status: 401,
              message: (body && body.message) || '请先登录'
            };
          }
          // 对齐 doc/permissions.md v1.1：不可读取/不存在统一 404；可读但不可操作或 CSRF 失败返回 403
          if (r.status === 404) {
            throw { type: 'not-found', status: 404, message: '无法访问该仓库，或你无权访问' };
          }
          if (r.status === 403) {
            throw { type: 'forbidden', status: 403, message: '无权执行该操作或会话校验失败，请刷新后重试' };
          }
          if (!r.ok) {
            throw { type: 'error', status: r.status, message: (body && body.message) || '操作失败' };
          }
          if (body && body.code && body.code !== 'OK') {
            throw { type: 'error', message: body.message || '操作失败' };
          }
          return body ? body.data : null;
        });
      });
  }

  function csrf() {
    return request('/auth/csrf').then(function (d) {
      return { headerName: d.headerName || 'X-CSRF-TOKEN', token: d.token };
    });
  }

  function mutate(method, path, body, isForm) {
    return csrf().then(function (c) {
      var headers = {};
      headers[c.headerName] = c.token;
      var opts = { method: method, headers: headers };
      if (body !== undefined) {
        if (isForm) { opts.body = body; }
        else { headers['Content-Type'] = 'application/json'; opts.body = JSON.stringify(body); }
      }
      return request(path, opts);
    });
  }

  /* ---------- 认证 ---------- */
  function getCurrentUser() {
    if (!MOCK) { return request('/auth/me'); }
    return delay(60).then(function () {
      var u = DB.users[DB.currentUserId];
      return { id: u.id, username: u.username, role: u.role };
    });
  }

  function login(username, password) {
    if (!MOCK) { return mutate('POST', '/auth/login', { username: username, password: password }); }
    return delay(100).then(function () {
      if (DB.passwords[username] !== password) {
        throw { type: 'auth-failed', message: '账号或密码错误，请重新输入' };
      }
      var found = Object.keys(DB.users).map(function (k) { return DB.users[k]; })
        .find(function (u) { return u.username === username; });
      DB.currentUserId = found.id;
      return { id: found.id, username: found.username, role: found.role };
    });
  }

  function register(username, password, confirmPassword) {
    if (!MOCK) {
      return mutate('POST', '/auth/register', {
        username: username, password: password, confirmPassword: confirmPassword
      });
    }
    return delay(100).then(function () {
      var exists = Object.keys(DB.users).some(function (k) { return DB.users[k].username === username; });
      if (exists) { throw { type: 'register-failed', message: '用户名已存在' }; }
      var newId = Math.max.apply(null, Object.keys(DB.users).map(Number)) + 1;
      DB.users[String(newId)] = { id: newId, username: username, role: 'STUDENT' };
      DB.passwords[username] = password;
      DB.currentUserId = newId;
      return { id: newId, username: username, role: 'STUDENT' };
    });
  }

  function logout() {
    if (!MOCK) { return mutate('POST', '/auth/logout'); }
    return delay(50).then(function () { return null; });
  }

  /* ---------- 课程仓库 ---------- */
  function visibleRepos(me) {
    return DB.repositories.filter(function (r) {
      return r.visibility === 'PUBLIC' || r.ownerId === me.id;
    });
  }

  function getRepos(keyword) {
    if (!MOCK) {
      var q = keyword ? '?keyword=' + encodeURIComponent(keyword) : '';
      return request('/repositories' + q);
    }
    return delay(100).then(function () {
      var me = DB.users[DB.currentUserId];
      var kw = (keyword || '').trim().toLowerCase();
      return visibleRepos(me).filter(function (r) {
        return !kw || r.name.toLowerCase().indexOf(kw) >= 0 || r.courseCode.toLowerCase().indexOf(kw) >= 0;
      }).map(clone);
    });
  }

  function getRepo(id) {
    if (!MOCK) { return request('/repositories/' + encodeURIComponent(id)); }
    return delay(80).then(function () {
      var me = DB.users[DB.currentUserId];
      var r = visibleRepos(me).find(function (x) { return String(x.id) === String(id); });
      if (!r) { throw { type: 'not-found', status: 404, message: '无法访问该仓库，或你无权访问' }; }
      return clone(r);
    });
  }

  function createRepo(data) {
    if (!MOCK) { return mutate('POST', '/repositories', data); }
    return delay(100).then(function () {
      var me = DB.users[DB.currentUserId];
      if (DB.repositories.some(function (r) { return r.courseCode === data.courseCode; })) {
        throw { type: 'duplicate', message: '该编号不可用' };
      }
      var id = Math.max.apply(null, [0].concat(DB.repositories.map(function (r) { return r.id; }))) + 1;
      var rec = {
        id: id, ownerId: me.id, ownerUsername: me.username, courseCode: data.courseCode,
        name: data.name, description: data.description || '', visibility: data.visibility || 'PUBLIC',
        createdAt: now(), updatedAt: now()
      };
      DB.repositories.push(rec);
      return clone(rec);
    });
  }

  function updateRepo(id, data) {
    if (!MOCK) {
      // UpdateRepositoryRequest 要求 name 与 visibility 均非空，先合并当前仓库字段
      return getRepo(id).then(function (current) {
        var payload = {
          name: data.name !== undefined ? data.name : current.name,
          description: data.description !== undefined ? data.description : (current.description || ''),
          visibility: data.visibility !== undefined ? data.visibility : current.visibility
        };
        return mutate('PUT', '/repositories/' + encodeURIComponent(id), payload);
      });
    }
    return delay(100).then(function () {
      var r = DB.repositories.find(function (x) { return String(x.id) === String(id); });
      if (!r) { throw { type: 'not-found', message: '无法访问该仓库，或你无权访问' }; }
      ['name', 'description', 'visibility'].forEach(function (k) {
        if (data[k] !== undefined) { r[k] = data[k]; }
      });
      r.updatedAt = now();
      return clone(r);
    });
  }

  function updateCourseCode(id, courseCode) {
    if (!MOCK) { return mutate('PATCH', '/repositories/' + encodeURIComponent(id) + '/course-code', { courseCode: courseCode }); }
    return delay(100).then(function () {
      var r = DB.repositories.find(function (x) { return String(x.id) === String(id); });
      if (!r) { throw { type: 'not-found', message: '无法访问该仓库，或你无权访问' }; }
      if (DB.repositories.some(function (x) { return x.id !== r.id && x.courseCode === courseCode; })) {
        throw { type: 'duplicate', message: '该编号不可用' };
      }
      r.courseCode = courseCode;
      r.updatedAt = now();
      return clone(r);
    });
  }

  function deleteRepo(id) {
    if (!MOCK) { return mutate('DELETE', '/repositories/' + encodeURIComponent(id)); }
    return delay(80).then(function () { return null; });
  }

  // 兼容旧调用：可见性切换走 PUT /api/repositories/{id}
  function switchVisibility(id, visibility) {
    return updateRepo(id, { visibility: visibility });
  }

  // 兼容旧调用：编号查重（仅前端提示用）
  function checkCourseCode(code) {
    return getRepos().then(function (list) {
      var exists = list.some(function (r) { return r.courseCode === code; });
      return { available: !exists, message: exists ? '该编号不可用' : '该编号可用' };
    });
  }

  /* ---------- 内容与文件 ---------- */
  function getContents(repoId, contentType) {
    if (!MOCK) {
      var q = contentType ? '?contentType=' + encodeURIComponent(contentType) : '';
      return request('/repositories/' + encodeURIComponent(repoId) + '/contents' + q);
    }
    return delay(80).then(function () {
      return DB.contents.filter(function (c) {
        return String(c.repositoryId) === String(repoId) && (!contentType || c.contentType === contentType);
      }).map(clone);
    });
  }

  function getContent(id) {
    if (!MOCK) { return request('/contents/' + encodeURIComponent(id)); }
    return delay(60).then(function () {
      var c = DB.contents.find(function (x) { return String(x.id) === String(id); });
      if (!c) { throw { type: 'not-found', status: 404, message: '无法访问该仓库，或你无权访问' }; }
      return clone(c);
    });
  }

  function createContent(repoId, data) {
    if (!MOCK) { return mutate('POST', '/repositories/' + encodeURIComponent(repoId) + '/contents', data); }
    return delay(80).then(function () {
      var me = DB.users[DB.currentUserId];
      var id = Math.max.apply(null, [0].concat(DB.contents.map(function (c) { return c.id; }))) + 1;
      var rec = {
        id: id, repositoryId: Number(repoId), authorId: me.id, authorUsername: me.username,
        contentType: data.contentType, title: data.title, bodyText: data.bodyText || null,
        parseStatus: null, originalName: null, fileSize: null, createdAt: now(), updatedAt: now()
      };
      DB.contents.push(rec);
      return clone(rec);
    });
  }

  function updateContent(id, data) {
    if (!MOCK) { return mutate('PUT', '/contents/' + encodeURIComponent(id), data); }
    return delay(80).then(function () {
      var c = DB.contents.find(function (x) { return String(x.id) === String(id); });
      if (c) { if (data.title !== undefined) c.title = data.title; if (data.bodyText !== undefined) c.bodyText = data.bodyText; c.updatedAt = now(); }
      return clone(c);
    });
  }

  function deleteContent(id) {
    if (!MOCK) { return mutate('DELETE', '/contents/' + encodeURIComponent(id)); }
    return delay(60).then(function () {
      DB.contents = DB.contents.filter(function (x) { return String(x.id) !== String(id); });
      return null;
    });
  }

  // 批量上传由后端逐文件处理，单文件失败不阻塞其余文件
  function uploadFiles(repoId, files) {
    if (!MOCK) {
      var form = new FormData();
      files.forEach(function (file) { form.append('files', file); });
      return mutate(
        'POST',
        '/repositories/' + encodeURIComponent(repoId) + '/contents/files/batch',
        form,
        true
      );
    }
    return delay(200).then(function () {
      return files.map(function (f, i) {
        var failed = /损坏|broken|error/i.test(f.name);
        return {
          index: i, ok: !failed,
          message: failed ? '解析失败，可重试' : '解析完成',
          data: { originalName: f.name, parseStatus: failed ? 'FAILED' : 'SUCCESS' }
        };
      });
    });
  }

  function reparseFile(repoId, contentId) {
    if (!MOCK) { return mutate('POST', '/repositories/' + encodeURIComponent(repoId) + '/contents/' + encodeURIComponent(contentId) + '/reparse'); }
    return delay(120).then(function () { return { id: Number(contentId), parseStatus: 'SUCCESS' }; });
  }

  /* ---------- AI 对话与问答 ---------- */
  function getConversations(repoId) {
    if (!MOCK) { return request('/repositories/' + encodeURIComponent(repoId) + '/ai/conversations'); }
    return delay(60).then(function () { return DB.conversations.filter(function (c) { return String(c.repositoryId) === String(repoId); }).map(clone); });
  }

  function createConversation(repoId, title) {
    if (!MOCK) { return mutate('POST', '/repositories/' + encodeURIComponent(repoId) + '/ai/conversations', { title: title }); }
    return delay(60).then(function () {
      var rec = { id: Date.now(), repositoryId: Number(repoId), userId: DB.currentUserId, title: title || '新对话', createdAt: now(), updatedAt: now() };
      DB.conversations.unshift(rec);
      return clone(rec);
    });
  }

  function getMessages(repoId, conversationId) {
    if (!MOCK) { return request('/repositories/' + encodeURIComponent(repoId) + '/ai/conversations/' + encodeURIComponent(conversationId) + '/messages'); }
    return delay(60).then(function () { return []; });
  }

  // 返回 AnswerResponse { conversationId, messageId, covered, answer, citations }
  function askAI(repoId, conversationId, question) {
    if (!MOCK) {
      return mutate('POST', '/repositories/' + encodeURIComponent(repoId) + '/ai/conversations/' + encodeURIComponent(conversationId) + '/ask', { question: question });
    }
    return delay(350).then(function () {
      if (/超时|timeout/i.test(question)) {
        throw { type: 'timeout', message: 'AI 服务超时，问题已保留，请重试' };
      }
      if (/洛必达|导数|极限|等价无穷小/.test(question)) {
        var chunks = DB.chunks.filter(function (c) {
          var content = DB.contents.find(function (x) { return x.id === c.contentId; });
          return content && String(content.repositoryId) === String(repoId);
        });
        return {
          conversationId: Number(conversationId), messageId: 1, covered: true,
          answer: '当两个无穷小量比值的极限为 1 时，可以在乘除运算中使用等价替换。\n需要注意，加减运算中直接替换可能导致结果错误。',
          citations: chunks.map(function (c) {
            var content = DB.contents.find(function (x) { return x.id === c.contentId; });
            return {
              chunkId: c.id,
              contentId: content.id,
              fileName: content.title,
              uploader: content.authorUsername,
              position: c.locationLabel,
              quote: c.textContent
            };
          })
        };
      }
      return { conversationId: Number(conversationId), messageId: 2, covered: false, answer: '当前资料未涉及', citations: [] };
    });
  }

  function getCitations(repoId, messageId) {
    if (!MOCK) { return request('/repositories/' + encodeURIComponent(repoId) + '/ai/messages/' + encodeURIComponent(messageId) + '/citations'); }
    return delay(50).then(function () { return []; });
  }

  /* ---------- 审计 ---------- */
  function getAudits(repoId, params) {
    if (!MOCK) { return request('/repositories/' + encodeURIComponent(repoId) + '/audits' + queryString(params)); }
    return delay(60).then(function () { return { records: [], total: 0, page: 1, size: 20, totalPages: 0 }; });
  }

  /* ---------- 管理员治理与审计 ---------- */
  function createAdminReposBatch(repositories) {
    if (!MOCK) {
      return mutate('POST', '/admin/repositories/batch', { repositories: repositories });
    }
    return delay(100).then(function () {
      var me = DB.users[DB.currentUserId];
      if (!me || me.role !== 'ADMIN') {
        throw { type: 'forbidden', status: 403, message: '无权批量创建课程仓库' };
      }
      var seen = {};
      repositories.forEach(function (item) {
        var key = String(item.courseCode || '').trim().toUpperCase();
        var exists = DB.repositories.some(function (repo) {
          return !repo.deletedAt && String(repo.courseCode).trim().toUpperCase() === key;
        });
        if (!key || seen[key] || exists) {
          throw { type: 'error', status: 409, message: '课程编号不可用：' + (item.courseCode || '') };
        }
        seen[key] = true;
      });
      var nextId = Math.max.apply(null, [0].concat(DB.repositories.map(function (repo) {
        return repo.id;
      }))) + 1;
      var created = repositories.map(function (item, index) {
        return {
          id: nextId + index,
          ownerId: me.id,
          ownerUsername: me.username,
          courseCode: String(item.courseCode).trim(),
          name: String(item.name).trim(),
          description: String(item.description || '').trim() || null,
          visibility: 'PUBLIC',
          createdAt: now(),
          updatedAt: now()
        };
      });
      DB.repositories.push.apply(DB.repositories, created);
      return created.map(clone);
    });
  }

  function getAdminRepos(params) {
    params = params || {};
    if (!MOCK) { return request('/admin/repositories' + queryString(params)); }
    return delay(80).then(function () {
      var kw = (params.keyword || '').trim().toLowerCase();
      var list = DB.repositories.filter(function (r) {
        return r.visibility === 'PUBLIC' && (!kw ||
          r.name.toLowerCase().indexOf(kw) >= 0 ||
          r.courseCode.toLowerCase().indexOf(kw) >= 0 ||
          String(r.ownerUsername || '').toLowerCase().indexOf(kw) >= 0);
      }).map(function (r) {
        var rec = clone(r);
        rec.contentCount = DB.contents.filter(function (c) {
          return String(c.repositoryId) === String(r.id);
        }).length;
        return rec;
      });
      var page = Number(params.page || 1);
      var size = Number(params.size || 10);
      var start = (page - 1) * size;
      return {
        records: list.slice(start, start + size),
        total: list.length,
        page: page,
        size: size,
        totalPages: list.length ? Math.ceil(list.length / size) : 0
      };
    });
  }

  function getAdminRepo(id) {
    if (!MOCK) { return request('/admin/repositories/' + encodeURIComponent(id)); }
    return getAdminRepos({ size: 100 }).then(function (page) {
      var repo = page.records.find(function (r) { return String(r.id) === String(id); });
      if (!repo) { throw { type: 'not-found', status: 404, message: '无法访问该仓库，或你无权访问' }; }
      return repo;
    });
  }

  function getAdminContents(repoId, contentType) {
    if (!MOCK) {
      return request('/admin/repositories/' + encodeURIComponent(repoId) + '/contents' +
        queryString({ contentType: contentType }));
    }
    return delay(60).then(function () {
      return DB.contents.filter(function (c) {
        return String(c.repositoryId) === String(repoId) &&
          (!contentType || c.contentType === contentType);
      }).map(clone);
    });
  }

  function deleteAdminContent(id) {
    if (!MOCK) { return mutate('DELETE', '/admin/contents/' + encodeURIComponent(id)); }
    return delay(60).then(function () {
      DB.contents = DB.contents.filter(function (c) { return String(c.id) !== String(id); });
      return null;
    });
  }

  function deleteAdminRepo(id) {
    if (!MOCK) { return mutate('DELETE', '/admin/repositories/' + encodeURIComponent(id)); }
    return delay(60).then(function () {
      DB.contents = DB.contents.filter(function (c) { return String(c.repositoryId) !== String(id); });
      DB.repositories = DB.repositories.filter(function (r) { return String(r.id) !== String(id); });
      return null;
    });
  }

  function getAdminAudits(params) {
    if (!MOCK) { return request('/admin/repositories/audits' + queryString(params)); }
    params = params || {};
    return delay(60).then(function () {
      var publicIds = DB.repositories.filter(function (r) {
        return r.visibility === 'PUBLIC';
      }).map(function (r) { return String(r.id); });
      var list = (DB.auditLogs || []).filter(function (log) {
        if (publicIds.indexOf(String(log.repositoryId)) < 0) { return false; }
        if (params.repositoryId && String(log.repositoryId) !== String(params.repositoryId)) { return false; }
        if (params.action && log.action !== params.action) { return false; }
        if (params.operatorId && String(log.actorId) !== String(params.operatorId)) { return false; }
        if (params.startTime && String(log.createdAt) < String(params.startTime)) { return false; }
        if (params.endTime && String(log.createdAt) > String(params.endTime)) { return false; }
        return true;
      }).sort(function (a, b) {
        return String(b.createdAt).localeCompare(String(a.createdAt));
      }).map(clone);
      var page = Number(params.page || 1);
      var size = Number(params.size || 20);
      var start = (page - 1) * size;
      return {
        records: list.slice(start, start + size),
        total: list.length,
        page: page,
        size: size,
        totalPages: list.length ? Math.ceil(list.length / size) : 0
      };
    });
  }

  /* ---------- 错题与学习记录 ---------- */
  function mistakeResponse(record) {
    var copy = clone(record);
    var repo = DB.repositories.find(function (r) {
      return String(r.id) === String(record.repositoryId);
    });
    copy.repositoryName = repo ? repo.name : '未知仓库';
    return copy;
  }

  function mockMistakePage(params) {
    params = params || {};
    var userId = DB.currentUserId;
    var own = (DB.learningRecords || []).filter(function (item) {
      return item.userId === userId;
    });
    var points = own.map(function (item) { return item.knowledgePoint; })
      .filter(function (point, index, list) { return list.indexOf(point) === index; })
      .sort();
    var reviewedFilter = null;
    if (params.reviewed !== undefined && params.reviewed !== null && params.reviewed !== '') {
      reviewedFilter = params.reviewed === true || params.reviewed === 'true';
    }
    var filtered = own.filter(function (item) {
      if (params.repositoryId && String(item.repositoryId) !== String(params.repositoryId)) { return false; }
      if (params.knowledgePoint && item.knowledgePoint !== params.knowledgePoint) { return false; }
      if (reviewedFilter !== null && !!item.reviewed !== reviewedFilter) { return false; }
      return true;
    }).sort(function (a, b) {
      return String(b.createdAt).localeCompare(String(a.createdAt)) || b.id - a.id;
    });
    var page = Number(params.page || 1);
    var size = Number(params.size || 20);
    var start = (page - 1) * size;
    var unreviewed = own.filter(function (item) { return !item.reviewed; }).length;
    return {
      records: filtered.slice(start, start + size).map(mistakeResponse),
      total: filtered.length,
      page: page,
      size: size,
      totalPages: filtered.length ? Math.ceil(filtered.length / size) : 0,
      summary: {
        total: own.length,
        unreviewed: unreviewed,
        reviewed: own.length - unreviewed,
        knowledgePointCount: points.length,
        knowledgePoints: points
      }
    };
  }

  function getMistakes(params) {
    if (!MOCK) {
      return request('/learning-records' + queryString(params));
    }
    return delay(80).then(function () {
      return clone(mockMistakePage(params));
    });
  }

  function addMistake(data) {
    if (!MOCK) {
      return mutate('POST', '/learning-records', {
        repositoryId: Number(data.repositoryId),
        knowledgePoint: data.knowledgePoint,
        question: data.question,
        reason: data.reason || ''
      });
    }
    return delay(80).then(function () {
      var me = DB.users[DB.currentUserId];
      var repo = visibleRepos(me).find(function (item) {
        return String(item.id) === String(data.repositoryId);
      });
      if (!repo) {
        throw { type: 'not-found', status: 404, message: '无法访问该仓库，或你无权访问' };
      }
      var id = Math.max.apply(null, [0].concat(DB.learningRecords.map(function (x) {
        return x.id;
      }))) + 1;
      var rec = {
        id: id,
        userId: DB.currentUserId,
        repositoryId: Number(data.repositoryId),
        knowledgePoint: data.knowledgePoint,
        question: data.question,
        reason: data.reason || null,
        reviewed: false,
        reviewedAt: null,
        createdAt: now(),
        updatedAt: now()
      };
      DB.learningRecords.unshift(rec);
      return clone(mistakeResponse(rec));
    });
  }

  function updateMistake(id, data) {
    if (!MOCK) {
      return mutate('PUT', '/learning-records/' + encodeURIComponent(id), {
        knowledgePoint: data.knowledgePoint,
        question: data.question,
        reason: data.reason || ''
      });
    }
    return delay(60).then(function () {
      var rec = DB.learningRecords.find(function (x) {
        return String(x.id) === String(id) && x.userId === DB.currentUserId;
      });
      if (!rec) {
        throw { type: 'not-found', status: 404, message: '学习记录不存在' };
      }
      rec.knowledgePoint = data.knowledgePoint;
      rec.question = data.question;
      rec.reason = data.reason || null;
      rec.updatedAt = now();
      return clone(mistakeResponse(rec));
    });
  }

  function markReviewed(id, reviewed) {
    if (!MOCK) {
      return mutate(
        'PATCH',
        '/learning-records/' + encodeURIComponent(id) + '/reviewed',
        { reviewed: !!reviewed }
      );
    }
    return delay(60).then(function () {
      var rec = DB.learningRecords.find(function (x) {
        return String(x.id) === String(id) && x.userId === DB.currentUserId;
      });
      if (!rec) {
        throw { type: 'not-found', status: 404, message: '学习记录不存在' };
      }
      rec.reviewed = !!reviewed;
      rec.reviewedAt = rec.reviewed ? now() : null;
      rec.updatedAt = now();
      return clone(mistakeResponse(rec));
    });
  }

  function deleteMistake(id) {
    if (!MOCK) {
      return mutate('DELETE', '/learning-records/' + encodeURIComponent(id));
    }
    return delay(60).then(function () {
      var before = DB.learningRecords.length;
      DB.learningRecords = DB.learningRecords.filter(function (item) {
        return !(String(item.id) === String(id) && item.userId === DB.currentUserId);
      });
      if (DB.learningRecords.length === before) {
        throw { type: 'not-found', status: 404, message: '学习记录不存在' };
      }
      return null;
    });
  }

  window.API = {
    MOCK: MOCK,
    getCurrentUser: getCurrentUser, login: login, register: register, logout: logout,
    getRepos: getRepos, getRepo: getRepo, createRepo: createRepo, updateRepo: updateRepo,
    updateCourseCode: updateCourseCode, deleteRepo: deleteRepo,
    switchVisibility: switchVisibility, checkCourseCode: checkCourseCode,
    getContents: getContents, getContent: getContent, createContent: createContent, updateContent: updateContent,
    deleteContent: deleteContent, uploadFiles: uploadFiles, reparseFile: reparseFile,
    getConversations: getConversations, createConversation: createConversation,
    getMessages: getMessages, askAI: askAI, getCitations: getCitations, getAudits: getAudits,
    createAdminReposBatch: createAdminReposBatch,
    getAdminRepos: getAdminRepos, getAdminRepo: getAdminRepo,
    getAdminContents: getAdminContents, deleteAdminContent: deleteAdminContent,
    deleteAdminRepo: deleteAdminRepo, getAdminAudits: getAdminAudits,
    getMistakes: getMistakes, addMistake: addMistake,
    updateMistake: updateMistake, markReviewed: markReviewed,
    deleteMistake: deleteMistake
  };
})();

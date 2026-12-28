/* 演示数据（仅供 api.js 的 MOCK 模式使用，页面不直接引用） */
/* 字段与 dev 后端 DTO 序列化结果保持一致的 camelCase；文案对齐 Figma 高保真原型 */
window.MOCK = {
  users: {
    '1': { id: 1, username: 'lin123', role: 'STUDENT' },
    '2': { id: 2, username: 'chen456', role: 'STUDENT' },
    '3': { id: 3, username: 'zhou789', role: 'STUDENT' },
    '4': { id: 4, username: 'admin', role: 'ADMIN' }
  },
  passwords: { lin123: '12345678', chen456: '12345678', zhou789: '12345678', admin: '12345678' },
  currentUserId: 1,

  // RepositoryResponse（contentCount / updatedLabel 为 MOCK 展示字段，真实模式回退到 getContents）
  repositories: [
    { id: 1, ownerId: 1, ownerUsername: 'lin123', courseCode: 'CS-101', name: '高等数学课程仓库', description: '极限、导数与积分的课件、笔记与复习问题。', visibility: 'PUBLIC', contentCount: 28, updatedLabel: '更新于 2 小时前', createdAt: '2026-09-01T08:00:00', updatedAt: '2026-12-03T10:32:00' },
    { id: 2, ownerId: 3, ownerUsername: 'zhou789', courseCode: 'CS-102', name: '线性代数课程仓库', description: '行列式、矩阵与向量空间专题资料共建。', visibility: 'PUBLIC', contentCount: 16, updatedLabel: '2天前', createdAt: '2026-09-05T10:00:00', updatedAt: '2026-12-01T20:28:00' },
    { id: 3, ownerId: 2, ownerUsername: 'chen456', courseCode: 'CS-103', name: '大学物理课程仓库', description: '力学、电磁学课件与典型题解析。', visibility: 'PUBLIC', contentCount: 21, updatedLabel: '昨天', createdAt: '2026-09-10T08:00:00', updatedAt: '2026-12-02T19:46:00' },
    { id: 4, ownerId: 1, ownerUsername: 'lin123', courseCode: 'CS-104', name: '我的线性代数私密仓库', description: '个人复习资料，仅自己可见，管理员也无法访问。', visibility: 'PRIVATE', contentCount: 6, updatedLabel: '更新于 2 小时前', createdAt: '2026-10-01T08:00:00', updatedAt: '2026-12-03T10:32:00' },
    { id: 5, ownerId: 1, ownerUsername: 'lin123', courseCode: 'CS-105', name: '操作系统备考笔记', description: '个人整理，进程、内存、文件系统章节。', visibility: 'PRIVATE', contentCount: 4, updatedLabel: '3天前', createdAt: '2026-10-12T08:00:00', updatedAt: '2026-11-30T11:30:00' }
  ],

  // ContentResponse
  contents: [
    { id: 1, repositoryId: 1, authorId: 1, authorUsername: 'lin123', contentType: 'FILE', title: '第三章 极限讲义.pdf', bodyText: '当 x 趋近于 0 时，sin x 与 x 是等价无穷小。\n\n可以利用该关系简化极限计算，但需要先确认使用条件。', parseStatus: 'SUCCESS', originalName: '第三章 极限讲义.pdf', fileSize: 2516582, createdAt: '2026-12-03T10:20:00', updatedAt: '2026-12-03T14:30:00' },
    { id: 2, repositoryId: 1, authorId: 1, authorUsername: 'lin123', contentType: 'NOTE', title: '极限求解方法比较', bodyText: '等价无穷小替换、洛必达法则与泰勒展开的适用场景比较。', parseStatus: null, originalName: null, fileSize: null, createdAt: '2026-12-03T09:35:00', updatedAt: '2026-12-03T09:35:00' },
    { id: 3, repositoryId: 1, authorId: 1, authorUsername: 'lin123', contentType: 'QUESTION', title: '为什么等价无穷小可以替换？', bodyText: '在乘除运算中为什么能用等价无穷小替换，加减运算为什么不行？', parseStatus: null, originalName: null, fileSize: null, createdAt: '2026-12-02T20:18:00', updatedAt: '2026-12-03T10:20:00' },
    { id: 4, repositoryId: 1, authorId: 1, authorUsername: 'lin123', contentType: 'FILE', title: '积分公式速查.docx', bodyText: null, parseStatus: 'PARSING', originalName: '积分公式速查.docx', fileSize: 204800, createdAt: '2026-12-03T11:05:00', updatedAt: '2026-12-03T11:06:00' },
    { id: 5, repositoryId: 1, authorId: 2, authorUsername: 'chen456', contentType: 'FILE', title: '线性代数复习提纲.docx', bodyText: null, parseStatus: 'FAILED', originalName: '线性代数复习提纲.docx', fileSize: 2202009, createdAt: '2026-12-02T18:20:00', updatedAt: '2026-12-02T18:21:00' },
    { id: 6, repositoryId: 2, authorId: 3, authorUsername: 'zhou789', contentType: 'FILE', title: '行列式专题.pdf', bodyText: null, parseStatus: 'SUCCESS', originalName: '行列式专题.pdf', fileSize: 786432, createdAt: '2026-12-01T20:10:00', updatedAt: '2026-12-01T20:12:00' }
  ],

  // document_chunks
  chunks: [
    { id: 101, contentId: 1, locationLabel: '第 18 页', textContent: '当 x 趋近于 0 时，sin x 与 x 是等价无穷小。' },
    { id: 102, contentId: 1, locationLabel: '第 18 页', textContent: '当两个无穷小量比值的极限为 1 时，可以在乘除运算中使用等价替换。需要注意，加减运算中直接替换可能导致结果错误。' }
  ],

  // AuditLogResponse
  auditLogs: [
    { id: 1, repositoryId: 1, actorId: 1, action: 'CREATE_REPOSITORY', targetType: 'REPOSITORY', targetId: 1, targetName: '高等数学课程仓库', targetCourseCode: 'CS-101', beforeData: null, afterData: { name: '高等数学课程仓库', visibility: 'PUBLIC' }, result: 'SUCCESS', createdAt: '2026-09-01T08:00:00' },
    { id: 2, repositoryId: 1, actorId: 1, action: 'UPDATE_REPOSITORY', targetType: 'REPOSITORY', targetId: 1, targetName: '高等数学课程仓库', targetCourseCode: 'CS-101', beforeData: { description: '旧简介' }, afterData: { description: '极限、导数与积分的课件、笔记与复习问题。' }, result: 'SUCCESS', createdAt: '2026-12-03T10:32:00' },
    { id: 3, repositoryId: 1, actorId: 2, action: 'CREATE_CONTENT', targetType: 'CONTENT', targetId: 5, targetName: '线性代数复习提纲.docx', targetCourseCode: null, beforeData: null, afterData: { contentType: 'FILE', parseStatus: 'FAILED' }, result: 'SUCCESS', createdAt: '2026-12-02T18:21:00' },
    { id: 4, repositoryId: 2, actorId: 3, action: 'CREATE_REPOSITORY', targetType: 'REPOSITORY', targetId: 2, targetName: '线性代数课程仓库', targetCourseCode: 'CS-102', beforeData: null, afterData: { name: '线性代数课程仓库', visibility: 'PUBLIC' }, result: 'SUCCESS', createdAt: '2026-09-05T10:00:00' }
  ],

  // 错题复盘（后端 learning_record 尚未实现，字段按需求报告 UC-05 推定）
  learningRecords: [
    { id: 1, userId: 1, repositoryId: 1, knowledgePoint: '洛必达法则', question: '0/0 型未定式什么时候不能直接洛必达？', reason: '忘记先验证分母导数不为零', reviewed: false, createdAt: '2026-11-29T21:10:00' },
    { id: 2, userId: 1, repositoryId: 1, knowledgePoint: '变上限积分', question: '上下限都是函数时求导，为什么要乘以上下限的导数？', reason: '', reviewed: false, createdAt: '2026-11-30T15:42:00' },
    { id: 3, userId: 1, repositoryId: 1, knowledgePoint: '等价无穷小', question: '加减运算中为什么不能直接用等价无穷小替换？', reason: '可能丢失高阶项', reviewed: true, createdAt: '2026-11-27T19:05:00' },
    { id: 4, userId: 1, repositoryId: 4, knowledgePoint: '矩阵秩', question: '初等行变换为什么不改变矩阵的秩？', reason: '', reviewed: true, createdAt: '2026-11-24T10:33:00' }
  ],

  // AiConversationResponse
  conversations: [
    { id: 1, repositoryId: 1, userId: 1, title: '极限定义怎么理解', createdAt: '2026-12-03T10:20:00', updatedAt: '2026-12-03T10:32:00' },
    { id: 2, repositoryId: 1, userId: 1, title: '等价无穷小使用条件', createdAt: '2026-12-02T20:10:00', updatedAt: '2026-12-02T20:28:00' },
    { id: 3, repositoryId: 3, userId: 1, title: '牛顿第二定律的应用', createdAt: '2026-12-01T19:30:00', updatedAt: '2026-12-01T19:46:00' }
  ]
};

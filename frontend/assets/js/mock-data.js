/* 演示数据（供 api.js 使用，页面不直接引用） */
/* 字段名与枚举值严格对齐 CourseNest 数据字典 v0.1 */
window.MOCK = {
  // 键使用数字 id 的字符串形式，与 users.id 对齐，便于按 id 直接取值
  users: {
    '1': { id: 1, username: 'lin123', global_role: 'STUDENT', status: 'ACTIVE', displayName: '林同学' },
    '2': { id: 2, username: 'chen456', global_role: 'STUDENT', status: 'ACTIVE', displayName: '陈同学' },
    '3': { id: 3, username: 'admin', global_role: 'ADMIN', status: 'ACTIVE', displayName: '管理员' }
  },
  currentUserId: 1,

  // course_repositories
  repositories: [
    { id: 1, owner_id: 1, course_code: 'MATH1001', name: '高等数学（上）期末冲刺', description: '覆盖极限、导数、积分三大章节的课件、真题与笔记，欢迎补充。', visibility: 'PUBLIC', deleted_at: null, active_course_code_key: 'MATH1001', created_at: '2026-09-01 08:00:00', updated_at: '2026-11-28 14:20:00' },
    { id: 2, owner_id: 2, course_code: 'CS2002', name: '数据结构与算法', description: '树、图、排序专题资料共建，含历年真题与知识点整理。', visibility: 'PUBLIC', deleted_at: null, active_course_code_key: 'CS2002', created_at: '2026-09-05 10:00:00', updated_at: '2026-11-26 09:15:00' },
    { id: 3, owner_id: 1, course_code: 'ENG3005', name: '大学英语四级备考', description: '听力、阅读、写作模板与高频词汇，持续更新中。', visibility: 'PUBLIC', deleted_at: null, active_course_code_key: 'ENG3005', created_at: '2026-09-10 08:00:00', updated_at: '2026-11-20 16:00:00' },
    { id: 4, owner_id: 1, course_code: 'MATH1020', name: '我的线性代数私密仓库', description: '个人复习资料，仅自己可见，管理员也无法访问。', visibility: 'PRIVATE', deleted_at: null, active_course_code_key: 'MATH1020', created_at: '2026-10-01 08:00:00', updated_at: '2026-11-30 20:05:00' },
    { id: 5, owner_id: 1, course_code: 'CS2101', name: '操作系统备考笔记', description: '个人整理，进程、内存、文件系统章节。', visibility: 'PRIVATE', deleted_at: null, active_course_code_key: 'CS2101', created_at: '2026-10-12 08:00:00', updated_at: '2026-11-18 11:30:00' }
  ],

  // repository_contents（FILE/NOTE/QUESTION 共用主表）
  contents: [
    { id: 1, repository_id: 1, author_id: 1, content_type: 'FILE', title: '高数上册期末真题.pdf', body_text: null, parse_status: 'SUCCESS', deleted_at: null, created_at: '2026-11-28 14:20:00', updated_at: '2026-11-28 14:22:00', pageCount: 12 },
    { id: 2, repository_id: 1, author_id: 2, content_type: 'FILE', title: '第三章-导数讲义.pptx', body_text: null, parse_status: 'SUCCESS', deleted_at: null, created_at: '2026-11-27 09:15:00', updated_at: '2026-11-27 09:17:00', pageCount: 28 },
    { id: 3, repository_id: 1, author_id: 1, content_type: 'FILE', title: '积分公式速查.docx', body_text: null, parse_status: 'PARSING', deleted_at: null, created_at: '2026-11-30 20:05:00', updated_at: '2026-11-30 20:06:00', pageCount: 0 },
    { id: 4, repository_id: 1, author_id: 2, content_type: 'NOTE', title: '洛必达法则使用条件', body_text: '适用于 0/0 与 ∞/∞ 型未定式，需满足可导且分母导数不为零。', parse_status: null, deleted_at: null, created_at: '2026-11-26 16:40:00', updated_at: '2026-11-26 16:40:00' },
    { id: 5, repository_id: 1, author_id: 1, content_type: 'QUESTION', title: '变上限积分求导疑问', body_text: '变上限积分求导时，上下限都是函数的情况如何处理？', parse_status: null, deleted_at: null, created_at: '2026-11-25 11:30:00', updated_at: '2026-11-25 11:30:00' },
    { id: 6, repository_id: 2, author_id: 2, content_type: 'FILE', title: '二叉树遍历专题.pdf', body_text: null, parse_status: 'SUCCESS', deleted_at: null, created_at: '2026-11-26 10:00:00', updated_at: '2026-11-26 10:02:00', pageCount: 16 }
  ],

  // document_chunks（AI 引用来源）
  chunks: [
    { id: 101, content_id: 1, location_label: '第 3 页', text_content: '洛必达法则适用于 0/0 型与 ∞/∞ 型未定式。' },
    { id: 102, content_id: 2, location_label: '第 12 页', text_content: '使用洛必达法则前需确认函数可导。' }
  ],

  // learning_record：错题与复盘（数据字典标注为 P1 阶段补充，字段按需求报告 UC-05 推定）
  // 需求：错题/疑问保存到当前仓库并绑定知识点；错因可留空；可按知识点筛选、标记已复盘、继续练习
  learning_records: [
    { id: 1, user_id: 1, repository_id: 1, knowledge_point: '洛必达法则', question: '0/0 型未定式什么时候不能直接洛必达？', reason: '忘记先验证分母导数不为零', reviewed: false, created_at: '2026-11-29 21:10:00' },
    { id: 2, user_id: 1, repository_id: 1, knowledge_point: '变上限积分', question: '上下限都是函数时求导，为什么要乘以上下限的导数？', reason: '', reviewed: false, created_at: '2026-11-30 15:42:00' },
    { id: 3, user_id: 1, repository_id: 1, knowledge_point: '洛必达法则', question: '∞/∞ 型能否连续使用洛必达？', reason: '每次使用都要重新验证条件', reviewed: true, created_at: '2026-11-27 19:05:00' },
    { id: 4, user_id: 1, repository_id: 4, knowledge_point: '矩阵秩', question: '初等行变换为什么不改变矩阵的秩？', reason: '', reviewed: true, created_at: '2026-11-24 10:33:00' }
  ],

  activeCourseCodes: ['MATH1001', 'CS2002', 'ENG3005', 'MATH1020', 'CS2101']
};

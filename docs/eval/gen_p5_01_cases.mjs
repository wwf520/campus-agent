import { writeFileSync } from 'node:fs'

// P5-01 评测用例集生成器：助学金 63 条（7 主题×9 问法，带依据条款）+ 其他业务 45 条（知识库待补充）
const DOC = '明德大学国家助学金评审办法（2026 年修订）'

const benefitThemes = [
  {
    chunkId: 16, clauseNo: '第一条', intent: 'POLICY_QA',
    answer: '为规范我校国家助学金评审工作，确保资助政策公平、公正、公开实施。',
    questions: [
      '国家助学金评审办法的制定目的是什么？',
      '这个办法是根据什么文件制定的？',
      '助学金评审为什么要强调公平公正公开？',
      '学校助学金评审办法依据哪个规定制定？',
      '国家助学金评审工作的总体要求是什么？',
      '评审办法第一条讲了什么内容？',
      '助学金评审工作遵循什么原则？',
      '这个评审办法是结合学校什么实际情况制定的？',
      '国家助学金评审制度为什么要规范？'
    ]
  },
  {
    chunkId: 17, clauseNo: '第二条', intent: 'POLICY_QA',
    answer: '国家助学金用于资助家庭经济困难的全日制本专科在校学生，帮助其顺利完成学业。',
    questions: [
      '国家助学金用来资助哪些学生？',
      '国家助学金的资助用途是什么？',
      '助学金主要帮助什么样的家庭？',
      '非全日制学生能申请国家助学金吗？',
      '国家助学金的资助对象是谁？',
      '助学金是为了帮助学生完成什么？',
      '研究生可以申请国家助学金吗？',
      '国家助学金是专门资助在校生的什么困难？',
      '家庭困难交不起学费可以申请助学金完成学业吗？'
    ]
  },
  {
    chunkId: 18, clauseNo: '第三条', intent: 'POLICY_QA',
    answer: '申请对象为具有我校正式学籍的全日制本专科在校学生，且已完成本学年家庭经济困难认定。',
    questions: [
      '申请国家助学金需要什么条件？',
      '申请助学金必须具有正式学籍吗？',
      '专科生可以申请国家助学金吗？',
      '申请助学金之前要先完成什么认定？',
      '没有做困难认定能申请国家助学金吗？',
      '国家助学金的申请对象范围是什么？',
      '休学状态的学生能申请国家助学金吗？',
      '申请助学金的学籍要求是什么？',
      '刚刚入学的新生能直接申请国家助学金吗？'
    ]
  },
  {
    chunkId: 19, clauseNo: '第四条', intent: 'POLICY_QA',
    answer: '困难认定分为特别困难、困难、一般困难三档，分别对应国家助学金一等、二等、三等申请资格。',
    questions: [
      '家庭经济困难认定结果分为哪几档？',
      '特别困难认定对应哪一等国家助学金？',
      '困难认定结果和助学金等级怎么对应？',
      '一般困难可以申请几等助学金？',
      '困难档对应国家助学金的哪一等？',
      '助学金一等二等三等和认定档次是什么关系？',
      '困难认定有哪几个类别？',
      '被认定为特别困难能拿几等助学金？',
      '家庭经济困难的档次按什么标准划分？'
    ]
  },
  {
    chunkId: 20, clauseNo: '第五条', intent: 'PROCESS_APPLY',
    answer: '评审按学年进行，通过智办校园平台提交申请，经学院初审、学校复审、公示后确定拟资助名单。',
    questions: [
      '国家助学金多久评审一次？',
      '助学金在哪里提交申请？',
      '助学金申请要经过哪些审核环节？',
      '申请提交之后学院和学校分别做什么？',
      '助学金拟资助名单要公示吗？',
      '国家助学金的评审流程是什么？',
      '智办校园平台能提交助学金申请吗？',
      '助学金评审按什么周期进行？',
      '申请助学金的完整步骤是什么？'
    ]
  },
  {
    chunkId: 21, clauseNo: '第六条', intent: 'POLICY_QA',
    answer: '资助标准为每生每年一等 4300 元、二等 3300 元、三等 2300 元，按学期发放，自 2026 年 9 月 1 日起施行。',
    questions: [
      '国家助学金一年发多少钱？',
      '一等助学金资助标准是多少？',
      '二等助学金一年多少钱？',
      '三等助学金资助标准是多少？',
      '助学金是分几次发放的？',
      '助学金按学期发放还是一次性发放？',
      '国家助学金每生每年的标准是多少？',
      '4300 元对应国家助学金哪一等？',
      '国家助学金新标准从什么时候开始施行？'
    ]
  },
  {
    chunkId: 15, clauseNo: null, intent: 'POLICY_QA',
    answer: '文件全称为《明德大学国家助学金评审办法（2026 年修订）》。',
    questions: [
      '学校国家助学金评审办法的全称是什么？',
      '助学金评审办法是 2026 年的修订版吗？',
      '明德大学的助学金文件叫什么名字？',
      '国家助学金评审办法是哪一年修订的？',
      '最新的国家助学金评审办法是哪一版？',
      '我们学校的助学金办法文件名称是什么？',
      '这份评审办法是哪个学校印发的？',
      '助学金评审制度文件属于什么类型？',
      '国家助学金评审办法有没有修订过？'
    ]
  }
]

const otherCategories = [
  {
    category: '奖学金', base: '国家奖学金/国家励志奖学金',
    items: [
      ['国家奖学金的申请条件是什么？', 'POLICY_QA'],
      ['国家励志奖学金的资助金额是多少？', 'POLICY_QA'],
      ['奖学金每学年什么时候评审？', 'POLICY_QA'],
      ['申请奖学金需要准备哪些材料？', 'MATERIAL_PREP'],
      ['奖学金评审的办理流程是怎样的？', 'PROCESS_APPLY'],
      ['奖学金评审结果在哪里查询？', 'PROGRESS_QUERY'],
      ['同一学年可以同时获得两项奖学金吗？', 'POLICY_QA'],
      ['奖学金证书怎么领取？', 'PROCESS_APPLY'],
      ['奖学金对成绩排名有什么要求？', 'POLICY_QA']
    ]
  },
  {
    category: '助学贷款', base: '生源地信用助学贷款',
    items: [
      ['生源地助学贷款怎么办理？', 'PROCESS_APPLY'],
      ['申请助学贷款需要哪些材料？', 'MATERIAL_PREP'],
      ['助学贷款每年最高可以贷多少？', 'POLICY_QA'],
      ['助学贷款的利息怎么计算？', 'POLICY_QA'],
      ['毕业后助学贷款怎么还款？', 'PROCESS_APPLY'],
      ['助学贷款续贷需要什么手续？', 'PROCESS_APPLY'],
      ['贷款到账情况怎么查询？', 'PROGRESS_QUERY'],
      ['共同借款人需要满足什么条件？', 'POLICY_QA'],
      ['退学后助学贷款怎么处理？', 'POLICY_QA']
    ]
  },
  {
    category: '请假销假', base: '学生请假销假',
    items: [
      ['学生请假怎么申请？', 'PROCESS_APPLY'],
      ['请病假需要提供什么材料？', 'MATERIAL_PREP'],
      ['请假审批进度怎么查询？', 'PROGRESS_QUERY'],
      ['事假一次最多能请几天？', 'POLICY_QA'],
      ['假期结束后怎么续假？', 'PROCESS_APPLY'],
      ['返校后销假怎么操作？', 'PROCESS_APPLY'],
      ['实习期间请假怎么办理？', 'POLICY_QA'],
      ['请假记录会影响评优评先吗？', 'POLICY_QA'],
      ['紧急离校来不及审批怎么办？', 'PROCESS_APPLY']
    ]
  },
  {
    category: '学籍异动', base: '休学/复学/转专业等学籍异动',
    items: [
      ['休学怎么办理？', 'PROCESS_APPLY'],
      ['复学需要准备哪些材料？', 'MATERIAL_PREP'],
      ['转专业申请流程是什么？', 'PROCESS_APPLY'],
      ['学籍异动办理进度怎么查？', 'PROGRESS_QUERY'],
      ['保留学籍最长可以保留几年？', 'POLICY_QA'],
      ['退学需要办理哪些手续？', 'PROCESS_APPLY'],
      ['学籍信息有误怎么变更？', 'PROCESS_APPLY'],
      ['申请转学需要满足什么条件？', 'POLICY_QA'],
      ['学籍证明在哪里开具？', 'PROCESS_APPLY']
    ]
  },
  {
    category: '毕业预审', base: '毕业资格预审',
    items: [
      ['毕业预审的流程是什么？', 'PROCESS_APPLY'],
      ['毕业预审需要核对哪些项目？', 'POLICY_QA'],
      ['学分不够还能正常毕业吗？', 'POLICY_QA'],
      ['毕业审核进度在哪里查询？', 'PROGRESS_QUERY'],
      ['申请学位需要满足什么条件？', 'POLICY_QA'],
      ['结业后怎么转毕业？', 'PROCESS_APPLY'],
      ['毕业需要提交哪些材料？', 'MATERIAL_PREP'],
      ['可以申请提前毕业吗？', 'POLICY_QA'],
      ['延期毕业怎么申请？', 'PROCESS_APPLY']
    ]
  }
]

function esc(value) {
  return String(value).replace(/'/g, "''")
}

function chunkJson(theme) {
  if (!theme.clauseNo) {
    return `'[{"docTitle":"${DOC}","clauseNo":null,"chunkId":${theme.chunkId}}]'`
  }
  return `'[{"docTitle":"${DOC}","clauseNo":"${theme.clauseNo}","chunkId":${theme.chunkId}}]'`
}

const lines = []
lines.push('-- =============================================================')
lines.push('-- P5-01 评测用例集（>=100）：助学金 63 条（7 主题 x 9 问法，带依据条款）')
lines.push('-- + 其他 5 类业务 45 条（知识库待补充，expected_chunks 为空）')
lines.push('-- 覆盖 6 类业务与四类意图；可重复执行（按分类清理后插入）')
lines.push('-- =============================================================')
lines.push('USE ca;')
lines.push('')
lines.push("DELETE FROM eval_case WHERE category IN ('P5-01 助学金政策','P5-01 多业务覆盖');")
lines.push('')
lines.push('INSERT INTO eval_case (question, expected_answer, expected_chunks, expected_intent, category, status) VALUES')

const rows = []
for (const theme of benefitThemes) {
  for (const question of theme.questions) {
    rows.push(`('${esc(question)}', '${esc(theme.answer)}', ${chunkJson(theme)}, '${theme.intent}', 'P5-01 助学金政策', 1)`)
  }
}
for (const group of otherCategories) {
  for (const [question, intent] of group.items) {
    const answer = `该问题属于${group.category}业务（${group.base}），当前知识库尚未收录对应政策条款，建议以学生手册或业务部门通知为准，或联系辅导员咨询。`
    rows.push(`('${esc(question)}', '${esc(answer)}', NULL, '${intent}', 'P5-01 多业务覆盖', 1)`)
  }
}
lines.push(rows.join(',\n') + ';')

writeFileSync('C:/Users/Reven/Desktop/AiWork/CampusAgent/db/eval_cases_p5_01.sql', lines.join('\n'), 'utf8')
console.log('rows =', rows.length)

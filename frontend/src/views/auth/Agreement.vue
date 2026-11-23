<template>
  <div class="content">
    <h3 class="page-title">社区公约与隐私政策</h3>

    <div class="agreement-card">
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        title="重要告知：本平台前台对他人匿名，但平台后台保留真实身份关联（BR-003）。"
        description="我们在下面第三节把「匿名到什么程度」和「后台能看到什么」逐条写清楚，不做含糊表述。"
      />

      <p class="meta">版本 v1.0 · 更新于 2026-11-23</p>

      <section>
        <h4>一、这是什么地方</h4>
        <p>
          校园树洞是一个面向<b>本校学生</b>的匿名表达空间：可以分享心情、吐槽日常、提问求助，
          也可以在别人难过时给一句回应。它按学校划分可见范围——你看到的树洞来自你所在的学校。
        </p>
      </section>

      <section>
        <h4>二、你的匿名是怎么实现的</h4>
        <ul>
          <li>昵称由系统从词表随机生成（如"今晚的橘猫"），<b>不能自己起名</b>——从源头避免昵称里出现真实姓名、学号、班级。</li>
          <li>同一条帖子内，你的昵称固定不变；<b>换一条帖子会换一个新昵称</b>。这样即使有人搜索某个昵称，也拼不出"同一个人发过的全部内容"。</li>
          <li>头像由你的浏览器本地按随机种子绘制，服务端<b>不保存任何头像图片</b>，因此头像不会成为跨帖追踪的标记。</li>
          <li>平台<b>不提供</b>"按昵称搜索用户"或"查看某人的全部发言"这类功能。</li>
        </ul>
      </section>

      <section>
        <h4>三、后台可溯：我们如实告诉你</h4>
        <ul>
          <li>数据库层保留"手机号 ↔ 匿名身份"的关联关系。这是为了在<b>违法内容、人身安全、司法或校内调查</b>等情形下能够追责。</li>
          <li>但产品界面<b>不提供</b>按匿名身份反查真人的功能：审核员只能看到匿名昵称与内容；管理端的手机号一律显示为脱敏形式（如 138****0001），连你本人在个人中心看到的也是脱敏值。</li>
          <li>任何涉及账号的处置都会留下操作日志（操作人、时间、理由、前后状态），可供事后审计。</li>
          <li><b>明确告知比含糊承诺更可信</b>：我们不承诺"平台完全查不到"，而是承诺"能查，但只在必要且受控的情形下查，并留痕"。</li>
        </ul>
      </section>

      <section>
        <h4>四、我们会记录什么、不收集什么</h4>
        <ul>
          <li><b>会记录</b>：匿名身份、正文、图片、情绪标签、发布时间、IP 归属地（<b>仅到省级</b>，当前版本尚未接入，可能为空）。</li>
          <li><b>不收集</b>：精确位置、通讯录、相册原始元数据、设备文件；本页面不申请任何设备权限。</li>
          <li>手机号仅用于登录与账号识别，任何界面都不展示原文。</li>
        </ul>
      </section>

      <section>
        <h4>五、图片：上传时就抹掉照片里的位置信息</h4>
        <ul>
          <li>支持 JPEG / PNG / GIF，<b>不支持 WebP</b>（当前服务端无法可靠剥离其元数据，宁可拒收也不放行）。</li>
          <li>服务端会把图片<b>解码后重新编码</b>，抹掉拍摄地点（GPS）、设备型号、拍摄时间等全部元数据，<b>并回读校验</b>；校验不通过直接拒收，不会"带着位置信息发出去"。</li>
          <li>单张不超过 10MB，单帖最多 9 张；长边超过 1920 像素会等比缩小（去掉用不到的分辨率，不是压缩画质）。</li>
        </ul>
      </section>

      <section>
        <h4>六、我们鼓励什么</h4>
        <p>
          真实表达、认真求助、互相托举。批评可以有，针对具体的人不行——<b>"对事"是树洞的价值，"挂人"是它的毒药</b>。
        </p>
      </section>

      <section>
        <h4>七、不允许发布的内容</h4>
        <ol>
          <li>违法违规、涉政有害信息；</li>
          <li>色情低俗内容；</li>
          <li>人身攻击、辱骂、歧视性言论；</li>
          <li>网络霸凌、骚扰、威胁、恐吓；</li>
          <li><b>点名挂人、人肉搜索</b>，或泄露他人姓名、学号、手机号、住址、照片等隐私；</li>
          <li>广告营销、诈骗、诱导引流；</li>
          <li>编造或散布谣言；</li>
          <li>宣扬自伤、自杀，或诱导他人自伤（此类内容我们优先提供帮助，而非简单删除）；</li>
          <li>其他侵犯他人合法权益的内容。</li>
        </ol>
      </section>

      <section>
        <h4>八、内容是怎么被审核的</h4>
        <ul>
          <li><b>机器初审</b>：敏感词库（含变形写法与拼音变体）＋ AI 辅助识别风险，可疑内容转为"待审核"。</li>
          <li><b>人工复核</b>：审核员结合内容与上下文处置，结果分四档：<b>通过 / 限流 / 屏蔽 / 封禁</b>。</li>
          <li>处置<b>必须选择理由</b>（如"包含人身攻击/辱骂内容"），理由会通过站内通知告诉你——这类审核通知属于必要告知，<b>不可关闭</b>。</li>
          <li>审核员<b>看不到你的真实身份</b>，这是系统的硬性设计，不是流程上的自觉。</li>
        </ul>
      </section>

      <section>
        <h4>九、定时销毁：内容会自己消失</h4>
        <ul>
          <li>发布时可选择销毁时间：<b>1 小时 / 6 小时 / 24 小时 / 7 天 / 永久</b>。</li>
          <li>到期后内容<b>自动销毁且不可恢复</b>（包括图片文件），这是你主动设定的，不是平台删帖。</li>
          <li>被屏蔽的内容在处置期间<b>暂停计时</b>（作为处理依据保留），如恢复为可见则重新计算销毁时间。</li>
        </ul>
      </section>

      <section>
        <h4>十、举报与紧急求助</h4>
        <ul>
          <li>任何登录用户都可以举报，共 9 类理由；同一人对同一内容只记一次，多人举报会合并为同一个审核任务并提升优先级。</li>
          <li>举报人的信息不会展示给被举报方。</li>
          <li>如果你或身边的人有自伤风险：系统会展示心理援助与校内心理咨询预约途径，并<b>不对该内容做限制</b>——求助信息应当被看见。</li>
        </ul>
      </section>

      <section>
        <h4>十一、账号与设置</h4>
        <ul>
          <li>一个手机号只能注册一个账号；密码需 8-20 位且同时包含字母与数字。</li>
          <li>连续 5 次密码错误会临时锁定 10 分钟（防暴力破解）。</li>
          <li>你可以关闭点赞 / 收藏 / 评论通知；<b>审核结果通知不可关闭</b>。</li>
          <li>修改密码后当前登录状态不会被迫下线（当前版本）。</li>
        </ul>
      </section>

      <section>
        <h4>十二、适用范围</h4>
        <p>
          内容按学校划分可见范围，你在注册时选定学校；当前版本不支持自行更换学校。
        </p>
      </section>

      <section>
        <h4>十三、变更与联系</h4>
        <ul>
          <li>本公约如有更新，会在本页公示并更新版本号；继续使用视为接受更新后的版本。</li>
          <li>对内容处置有异议、或发现严重违规内容，可通过校内项目负责人 / 课程助教反馈（演示环境不设独立客服渠道）。</li>
        </ul>
      </section>

      <p class="foot-note">
        注册时勾选"我已阅读并同意"，即表示你已阅读并同意本公约与隐私政策；该勾选不会被默认勾选，需要你主动选择。
      </p>

      <router-link to="/register" class="back-link">返回注册</router-link>
    </div>
  </div>
</template>

<style scoped>
.agreement-card {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 20px;
  margin-top: 12px;
}

.meta {
  margin: 14px 0 0;
  font-size: 12px;
  color: var(--text-3);
}

section {
  margin-top: 18px;
}

section h4 {
  margin: 0 0 8px;
  font-size: 15px;
  color: var(--text-1);
}

.agreement-card p {
  color: var(--text-2);
  line-height: 1.8;
  font-size: 14px;
}

.agreement-card ul,
.agreement-card ol {
  margin: 0;
  padding-left: 20px;
  color: var(--text-2);
  line-height: 1.8;
  font-size: 14px;
}

.agreement-card li {
  margin: 4px 0;
}

.agreement-card b {
  color: var(--text-1);
}

.foot-note {
  margin-top: 20px;
  padding-top: 12px;
  border-top: 1px solid var(--border);
  font-size: 13px;
  color: var(--text-3);
}

.back-link {
  display: inline-block;
  margin-top: 12px;
  color: var(--accent);
  font-size: 13px;
}
</style>

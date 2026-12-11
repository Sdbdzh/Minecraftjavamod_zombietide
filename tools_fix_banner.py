# -*- coding: utf-8 -*-
"""v0.2.175：修同步提示误弹 / 改页面内横幅 / 只给 OP / 禁用态无 hover"""
import io


def load(p):
    return io.open(p, encoding="utf-8", newline="").read()


def save(p, s):
    io.open(p, "w", encoding="utf-8", newline="").write(s)


def rep(s, old, new, tag=""):
    assert s.count(old) == 1, (tag, old[:70], s.count(old))
    return s.replace(old, new, 1)


# ══════════════ 1) FlatButton：禁用态不显示 hover ══════════════
p = "src/main/java/com/enik/zombietide/client/gui/settings/control/FlatButton.java"
s = load(p)
s = rep(s, """        boolean hover = isHoveredOrFocused();""",
"""        // 【v0.2.175】禁用态（!active）不能有悬停高亮：原先只判 hover，
        // 「应用」按钮无改动时虽然点不动，鼠标扫过仍会亮一下，像是可点。
        boolean hover = this.active && isHoveredOrFocused();""", tag="hover")
s = rep(s, """    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int x = getX();""",
"""    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (!this.visible) return;   // 【v0.2.175】本按钮由设置页手动 render，需自己挡不可见态
        int x = getX();""", tag="visible")
save(p, s)
print("OK FlatButton")


# ══════════════ 2) Screen：横幅字段 + 初始化 lastSyncedServerConfig ══════════════
p = "src/main/java/com/enik/zombietide/client/ZombietideSettingsScreen.java"
s = load(p)

s = rep(s, """    /** 【v0.2.174】本页面最近一次发给服务端的配置：用于区分「自己发的回包」与「别人改的下发」，避免每次应用都弹同步提示 */
    private ZombietideConfig lastPushedConfig;""",
"""    /** 【v0.2.174】本页面最近一次发给服务端的配置：用于区分「自己发的回包」与「别人改的下发」，避免每次应用都弹同步提示 */
    private ZombietideConfig lastPushedConfig;

    /**
     * 【v0.2.175】页面内横幅提示（替代聊天栏 toast——设置页是全屏 GUI，聊天栏被遮住根本看不见）。
     * <p>只有「别人改了服务端配置」时才显示；本页应用出去的回包静默。
     */
    private String bannerText;
    private long bannerUntilMs;""", tag="横幅字段")

s = rep(s, """        // baseline：打开页面那一刻的真实状态，「放弃」回到这里
        this.baselineConfig = this.config;""",
"""        // 【v0.2.175】必须先把「上次同步的广播实例」初始化为当前值：
        // 否则字段为 null，第一次 render 必然判为「服务端推了新配置」→ 每次打开页面都弹同步提示。
        this.lastSyncedServerConfig = com.enik.zombietide.config.ConfigManager.getClientConfig();
        // baseline：打开页面那一刻的真实状态，「放弃」回到这里
        this.baselineConfig = this.config;""", tag="初始化同步基准")

# ══════════════ 3) 下发覆盖：只给 OP + 改横幅 ══════════════
s = rep(s, """            boolean mine = latest.equals(this.lastPushedConfig);
            this.config = latest;
            this.baselineConfig = latest;
            if (!mine) {
                toast(tr("zombietide.settings.toast.server_synced"));
                this.rebuildWidgets();
            }""",
"""            boolean mine = latest.equals(this.lastPushedConfig);
            this.config = latest;
            this.baselineConfig = latest;
            // 【v0.2.175】只在「确实是别人改的」且「本人是世界级配置管理员」时提示：
            // 普通玩家只有 HUD/氛围两页（纯本机），服务端配置对他们没有意义，不该被打扰。
            if (!mine && canWorldConfig()) {
                this.bannerText = tr("zombietide.settings.banner.server_synced");
                this.bannerUntilMs = Util.getMillis() + 5000L;
                this.rebuildWidgets();
            }""", tag="下发提示")

# ══════════════ 4) render：绘制横幅 ══════════════
s = rep(s, """        // 【v0.2.174】按钮状态每帧按 hasChanges() 刷新（Sodium 的联动语义）""",
"""        // 【v0.2.175】页面内横幅（黄色）：替代聊天栏提示，几秒后自动消失
        if (this.bannerText != null && Util.getMillis() < this.bannerUntilMs) {
            int bw = this.font.width(this.bannerText);
            int bx = Math.max(8, (this.width - bw) / 2);
            guiGraphics.fill(bx - 8, 6, bx + bw + 8, 22, 0xAA1A1400);
            guiGraphics.drawString(this.font, this.bannerText, bx, 10, 0xFFFF55, true);
        }

        // 【v0.2.174】按钮状态每帧按 hasChanges() 刷新（Sodium 的联动语义）""", tag="绘制横幅")

# ══════════════ 5) 不可见按钮不渲染 ══════════════
s = rep(s, """            this.resetPageBtn.visible = changed;             // 放弃：有改动才显示
            this.resetPageBtn.render(guiGraphics, mouseX, mouseY, partialTick);""",
"""            this.resetPageBtn.visible = changed;             // 放弃：有改动才显示
            if (this.resetPageBtn.visible) {
                this.resetPageBtn.render(guiGraphics, mouseX, mouseY, partialTick);
            }""", tag="可见性渲染")

save(p, s)
print("OK ZombietideSettingsScreen")


# ══════════════ 6) 语言键：新增 banner 文案（替换旧 toast 键） ══════════════
import json
ZH = {"zombietide.settings.banner.server_synced":
      "服务端的配置已更新，你未应用的改动已被覆盖"}
EN = {"zombietide.settings.banner.server_synced":
      "Server config was updated; your unapplied changes were overwritten"}
for lang, add in (("zh_cn", ZH), ("en_us", EN)):
    fp = f"src/main/resources/assets/enik_zombietide/lang/{lang}.json"
    d = json.load(io.open(fp, encoding="utf-8"))
    d.update(add)
    io.open(fp, "w", encoding="utf-8", newline="\n").write(
        json.dumps(d, ensure_ascii=False, indent=2) + "\n")
    print(f"OK {lang} 键数 {len(d)}")

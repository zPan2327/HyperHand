package io.github.zpan2327.hyperhand

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

/**
 * 设置页的全部可编辑值。
 *
 * 字段与 `SettingsPage.applyTo()` 里那 38 个 `putExtra` 一一对应，**不做任何合并或重命名** ——
 * 配置键名、数值格式（小数位）、比例值的存储单位（0.05 而不是 5）全部保持原样，
 * 保证广播出去的内容与旧实现逐字节相同，SystemUI 侧完全无感。
 *
 * 注意比例类字段的**两套单位**：
 * - `zoneRatio` / `widthRatio` / `zoneBias` 在这里存的是**真实比例**（0.05、0.20、-0.40）；
 * - UI 上显示的是百分数（5%、20%、-40%），转换在 `SettingsScreen` 里做。
 *
 * 旧实现由每个 `Ui.ValueRow` 自己持有值，这里改成不可变快照 —— 好处是
 * 「展开/收起卡片」「切主题重建 Activity」都不会丢值，因为值不在 View 里。
 */
data class SettingsValues(
    // ---------------- 单手模式：开关
    val enabled: Boolean,
    val monitorEnabled: Boolean,
    val shadeGuard: Boolean,
    val claimZone: Boolean,
    val slowEnabled: Boolean,
    val adaptive: Boolean,
    val blurBg: Boolean,
    val endBoost: Boolean,
    val zoneRatioMode: Boolean,
    val topShade: Boolean,
    // ---------------- 模式与识别
    val mode: Int,
    val minDyDp: Float,
    val minVelDp: Float,
    val slowDyDp: Float,
    val minAvgVelDp: Float,
    val minConfidence: Float,
    // ---------------- 触发区
    val zoneDp: Float,
    val zoneRatio: Float,
    val widthRatio: Float,
    val zoneBias: Float,
    // ---------------- 算法
    val maxSlope: Float,
    val velWindowMs: Float,
    val maxVelocityDp: Float,
    val minMonotonic: Float,
    val cooldownMs: Float,
    val launcherHotDp: Float,
    // ---------------- 外观与动效
    val blurRadiusDp: Float,
    val blurDim: Float,
    val animScale: Float,
    val animCurve: Int,
    // ---------------- 面板手势
    val endZoneDp: Float,
    val topShadeDyDp: Float,
    val topShadeSide: Int,
    // ---------------- 快捷菜单滑选
    val slideEnabled: Boolean,
    val slideAngleDeg: Float,
    val slideSlopDp: Float,
    val slideMinTravelDp: Float,
)

/**
 * 设置页 ViewModel。
 *
 * 与旧实现的差别只在「值放哪」：旧版每个 `Ui.ValueRow` 自己存一份，提交时从 View 里读回来；
 * 这里值在 `StateFlow` 里，提交时直接把快照编码成广播 —— 不存在「界面改了但没提交」
 * 或「提交了但界面没跟上」的错位，因为两者是同一份数据。
 *
 * 保存仍是「每次改动立即广播」，与原版一致（原版 `markDirty()` 就是 `host.save()`）。
 */
class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val _values = MutableStateFlow(load(app))
    val values: StateFlow<SettingsValues> = _values.asStateFlow()

    @Volatile private var lastCommitLogAt = 0L

    /** 改一个值并立即提交（等同旧的 `markDirty()` → `save()`）。 */
    fun edit(block: (SettingsValues) -> SettingsValues) {
        _values.update(block)
        commit()
    }

    /** 只改值、不提交 —— 用于「恢复默认」：一次性改完再统一提交。 */
    fun editSilently(block: (SettingsValues) -> SettingsValues) {
        _values.update(block)
    }

    /** 把当前快照打包成 `ACTION_SET` 广播发给 SystemUI。对应旧的 `SettingsPage.applyTo`。 */
    fun commit() {
        val v = _values.value
        val app = getApplication<Application>()
        val intent = Intent(HyperHand.ACTION_SET).apply {
            setPackage("com.android.systemui")
            putExtra(Cfg.K_ENABLED, flag(v.enabled))
            putExtra(Cfg.K_MONITOR_ENABLED, flag(v.monitorEnabled))
            // 调试开关不在设置主界面，直通现值（与旧实现一致）。
            putExtra(Cfg.K_DEBUG, flag(Cfg.get(app).debug))
            putExtra(Cfg.K_SHADE_GUARD, flag(v.shadeGuard))
            putExtra(Cfg.K_CLAIM_ZONE, flag(v.claimZone))
            putExtra(Cfg.K_SLOW_ENABLED, flag(v.slowEnabled))
            putExtra(Cfg.K_ADAPTIVE, flag(v.adaptive))
            putExtra(Cfg.K_MODE, v.mode.toString())
            putExtra(Cfg.K_MIN_DY_DP, fmt(v.minDyDp, 0))
            putExtra(Cfg.K_MIN_VEL_DP, fmt(v.minVelDp, 0))
            putExtra(Cfg.K_SLOW_DY_DP, fmt(v.slowDyDp, 0))
            putExtra(Cfg.K_MIN_AVG_VEL, fmt(v.minAvgVelDp, 0))
            putExtra(Cfg.K_MIN_CONFIDENCE, fmt(v.minConfidence, 2))
            putExtra(Cfg.K_ZONE_DP, fmt(v.zoneDp, 0))
            putExtra(Cfg.K_ZONE_RATIO_MODE, flag(v.zoneRatioMode))
            // 存储单位是比例：UI 的 5% → 0.05，保留 3 位（与旧实现 fmt(x/100, 3) 一致）。
            putExtra(Cfg.K_ZONE_RATIO, fmt(v.zoneRatio, 3))
            putExtra(Cfg.K_WIDTH_RATIO, fmt(v.widthRatio, 2))
            putExtra(Cfg.K_ZONE_BIAS, fmt(v.zoneBias, 2))
            putExtra(Cfg.K_MAX_SLOPE, fmt(v.maxSlope, 1))
            putExtra(Cfg.K_VEL_WINDOW_MS, fmt(v.velWindowMs, 0))
            putExtra(Cfg.K_MAX_VELOCITY, fmt(v.maxVelocityDp, 0))
            putExtra(Cfg.K_MIN_MONOTONIC, fmt(v.minMonotonic, 2))
            putExtra(Cfg.K_COOLDOWN_MS, fmt(v.cooldownMs, 0))
            putExtra(Cfg.K_LAUNCHER_HOT_DP, fmt(v.launcherHotDp, 0))
            putExtra(Cfg.K_BLUR_BG, flag(v.blurBg))
            putExtra(Cfg.K_BLUR_RADIUS, fmt(v.blurRadiusDp, 0))
            putExtra(Cfg.K_BLUR_DIM, fmt(v.blurDim, 0))
            putExtra(Cfg.K_ANIM_SCALE, fmt(v.animScale, 2))
            putExtra(Cfg.K_ANIM_CURVE, v.animCurve.toString())
            putExtra(Cfg.K_END_BOOST, flag(v.endBoost))
            putExtra(Cfg.K_END_ZONE_DP, fmt(v.endZoneDp, 0))
            putExtra(Cfg.K_TOP_SHADE, flag(v.topShade))
            putExtra(Cfg.K_TOP_SHADE_DY_DP, fmt(v.topShadeDyDp, 0))
            putExtra(Cfg.K_TOP_SHADE_SIDE, v.topShadeSide.toString())
            putExtra(Cfg.K_SLIDE_ENABLED, flag(v.slideEnabled))
            putExtra(Cfg.K_SLIDE_ANGLE_DEG, fmt(v.slideAngleDeg, 0))
            putExtra(Cfg.K_SLIDE_SLOP_DP, fmt(v.slideSlopDp, 0))
            putExtra(Cfg.K_SLIDE_MIN_TRAVEL_DP, fmt(v.slideMinTravelDp, 0))
        }
        try {
            app.sendBroadcast(intent)
        } catch (t: Throwable) {
            // 与旧实现一致：广播发不出去不影响本地状态（下一次改动会再发一遍）。
            HyperLog.w("Settings", "send ACTION_SET broadcast failed", t)
        }
        // 拖动数值时 edit 会高频触发，限流为最多每 1.5s 记一条关键参数快照，避免日志刷屏。
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastCommitLogAt >= 1500L) {
            lastCommitLogAt = now
            HyperLog.i(
                "Settings",
                "commit: enabled=${v.enabled}, slide=${v.slideEnabled}, mode=${v.mode}, " +
                    "zone=${v.zoneDp}dp/ratio=${v.zoneRatio}, width=${v.widthRatio}, minDy=${v.minDyDp}, minVel=${v.minVelDp}, " +
                    "blur=${v.blurBg}/${v.blurRadiusDp}, anim=${v.animScale}/curve${v.animCurve}, slideAngle=${v.slideAngleDeg}",
            )
        }
    }

    /** 动画参数单独即时下发（旧的 `applyAnimNow()`）：方便「改一点、滑一下」地试手感。 */
    fun commitAnimNow() {
        val v = _values.value
        val app = getApplication<Application>()
        try {
            app.sendBroadcast(
                Intent(HyperHand.ACTION_SET).apply {
                    setPackage("com.android.systemui")
                    putExtra(Cfg.K_ANIM_CURVE, v.animCurve.toString())
                    putExtra(Cfg.K_ANIM_SCALE, fmt(v.animScale, 2))
                },
            )
        } catch (t: Throwable) {
            // 纯外观，失败不影响其余已提交的配置。
        }
    }

    /** 恢复默认：数值与开关一次性重置（对应旧的 `applyDefaults()`），调用方负责再 `commit()`。 */
    fun resetDefaults() {
        HyperLog.i("Settings", "resetDefaults to preset natural")
        val natural = Cfg.MODE_NATURAL
        val preset = Cfg.preset(natural)
        _values.value = _values.value.copy(
            enabled = true,
            monitorEnabled = true,
            shadeGuard = true,
            claimZone = true,
            slowEnabled = true,
            adaptive = true,
            blurBg = true,
            mode = natural,
            minDyDp = preset.minDyDp,
            minVelDp = preset.velLowDp,
            slowDyDp = preset.slowDyDp,
            minAvgVelDp = preset.slowLowDp,
            minConfidence = preset.confidence,
            zoneDp = Cfg.DEF_ZONE_DP.toFloat(),
            zoneRatioMode = true,
            zoneRatio = Cfg.DEF_ZONE_RATIO.toFloat(),
            widthRatio = Cfg.DEF_WIDTH_RATIO.toFloat(),
            zoneBias = Cfg.DEF_ZONE_BIAS.toFloat(),
            maxSlope = Cfg.DEF_MAX_SLOPE.toFloat(),
            velWindowMs = Cfg.DEF_VEL_WINDOW_MS.toFloat(),
            maxVelocityDp = Cfg.DEF_MAX_VELOCITY.toFloat(),
            minMonotonic = Cfg.DEF_MIN_MONOTONIC.toFloat(),
            cooldownMs = Cfg.DEF_COOLDOWN_MS.toFloat(),
            launcherHotDp = Cfg.DEF_LAUNCHER_HOT_DP.toFloat(),
            blurRadiusDp = Cfg.DEF_BLUR_RADIUS.toFloat(),
            blurDim = Cfg.DEF_BLUR_DIM.toFloat(),
            animCurve = Cfg.DEF_ANIM_CURVE,
            animScale = Cfg.DEF_ANIM_SCALE.toFloat(),
            endBoost = true,
            endZoneDp = Cfg.DEF_END_ZONE_DP.toFloat(),
            topShade = true,
            topShadeDyDp = Cfg.DEF_TOP_SHADE_DY_DP.toFloat(),
            topShadeSide = Cfg.DEF_TOP_SHADE_SIDE,
            slideEnabled = true,
            slideAngleDeg = Cfg.DEF_SLIDE_ANGLE_DEG.toFloat(),
            slideSlopDp = Cfg.DEF_SLIDE_SLOP_DP.toFloat(),
            slideMinTravelDp = Cfg.DEF_SLIDE_MIN_TRAVEL_DP.toFloat(),
        )
    }

    /** 切模式：把该模式的推荐值填进识别参数（对应旧的 `applyMode()`）。 */
    fun applyMode(mode: Int) {
        val preset = Cfg.preset(mode)
        edit {
            it.copy(
                mode = mode,
                minDyDp = preset.minDyDp,
                minVelDp = preset.velLowDp,
                slowDyDp = preset.slowDyDp,
                minAvgVelDp = preset.slowLowDp,
                minConfidence = preset.confidence,
            )
        }
    }

    private companion object {

        fun load(app: Application): SettingsValues {
            val c = Cfg.get(app)
            return SettingsValues(
                enabled = c.enabled,
                monitorEnabled = c.monitorEnabled,
                shadeGuard = c.shadeGuard,
                claimZone = c.claimZone,
                slowEnabled = c.slowEnabled,
                adaptive = c.adaptive,
                blurBg = c.blurBg,
                endBoost = c.endBoost,
                zoneRatioMode = c.zoneRatioMode,
                topShade = c.topShade,
                mode = c.mode,
                minDyDp = c.minDyDp.toFloat(),
                minVelDp = c.minVelDp.toFloat(),
                slowDyDp = c.slowDyDp.toFloat(),
                minAvgVelDp = c.minAvgVelDp.toFloat(),
                minConfidence = c.minConfidence.toFloat(),
                zoneDp = c.zoneDp.toFloat(),
                zoneRatio = c.zoneRatio.toFloat(),
                widthRatio = c.widthRatio.toFloat(),
                zoneBias = c.zoneBias.toFloat(),
                maxSlope = c.maxSlope.toFloat(),
                velWindowMs = c.velWindowMs.toFloat(),
                maxVelocityDp = c.maxVelocityDp.toFloat(),
                minMonotonic = c.minMonotonic.toFloat(),
                cooldownMs = c.cooldownMs.toFloat(),
                launcherHotDp = c.launcherHotDp.toFloat(),
                blurRadiusDp = c.blurRadiusDp.toFloat(),
                blurDim = c.blurDim.toFloat(),
                animScale = c.animScale.toFloat(),
                animCurve = c.animCurve,
                endZoneDp = c.endZoneDp.toFloat(),
                topShadeDyDp = c.topShadeDyDp.toFloat(),
                topShadeSide = c.topShadeSide,
                slideEnabled = c.slideEnabled,
                slideAngleDeg = c.slideAngleDeg.toFloat(),
                slideSlopDp = c.slideSlopDp.toFloat(),
                slideMinTravelDp = c.slideMinTravelDp.toFloat(),
            )
        }

        fun flag(b: Boolean): String = if (b) "1" else "0"

        /** 与 `Ui.fmt` 逐字一致：0 位小数走整数，其余用 US locale 固定小数位。 */
        fun fmt(value: Float, decimals: Int): String =
            if (decimals <= 0) {
                Math.round(value).toString()
            } else {
                String.format(Locale.US, "%." + decimals + "f", value)
            }
    }
}

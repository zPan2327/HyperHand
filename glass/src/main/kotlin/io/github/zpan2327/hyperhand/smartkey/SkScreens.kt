package io.github.zpan2327.hyperhand.smartkey

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.zpan2327.hyperhand.theme.LocalSkBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.zpan2327.hyperhand.glass.R
import io.github.zpan2327.hyperhand.smartkey.data.AppCatalog
import io.github.zpan2327.hyperhand.smartkey.data.Condition
import io.github.zpan2327.hyperhand.smartkey.data.ConditionType
import io.github.zpan2327.hyperhand.smartkey.data.ModuleStatus
import io.github.zpan2327.hyperhand.smartkey.data.Rule
import io.github.zpan2327.hyperhand.smartkey.data.RuleRepository
import io.github.zpan2327.hyperhand.smartkey.ui.AppPickerScreen
import io.github.zpan2327.hyperhand.smartkey.ui.ConditionTypePickerContent
import io.github.zpan2327.hyperhand.smartkey.ui.EditRuleScreenContent
import io.github.zpan2327.hyperhand.smartkey.ui.HomeScreen
import io.github.zpan2327.hyperhand.smartkey.ui.SkDiscardChangesDialog
import io.github.zpan2327.hyperhand.smartkey.ui.SmartKeyScaffold
import io.github.zpan2327.hyperhand.smartkey.ui.SmartKeyScaffoldContent
import io.github.zpan2327.hyperhand.smartkey.ui.StatusScreenContent
import io.github.zpan2327.hyperhand.smartkey.ui.rememberSkHaptics
import io.github.zpan2327.hyperhand.theme.hyperSkBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

/**
 * 智能按键映射流程的共享会话。
 *
 * 迁移到单 Activity + Miuix `NavDisplay` 后，页面之间不再靠 `startActivityForResult`
 * 传递结果：编辑页 / 条件页把「等待结果」的标记放在这里，目标页确认后写入结果并弹栈，
 * 来源页在重新出现时消费。另附一个数据版本号，规则增删改后通知首页 / 状态页重读。
 */
class SkNavSession {
    var dataRevision by mutableIntStateOf(0)
        private set

    var pendingCondition by mutableStateOf<Condition?>(null)
    var pendingAppPick by mutableStateOf<SkAppPickResult?>(null)

    fun notifyDataChanged() {
        dataRevision++
    }
}

/** 「更换应用」的结果：替换编辑中草稿第 [appIndex] 条条件的包名列表。 */
data class SkAppPickResult(
    val editToken: Long,
    val appIndex: Int,
    val packages: List<String>,
)

// ---------------------------------------------------------------- 首页

@Composable
fun SkHomeScreen(
    session: SkNavSession,
    onBack: () -> Unit,
    onOpenStatus: () -> Unit,
    onOpenEdit: (ruleId: String?) -> Unit,
) {
    val context = LocalContext.current
    val repo = remember { RuleRepository(context) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        AppCatalog.prewarm(context)
        // 预热 root 授权 + 同步已有规则：首次写 Settings.Global 需要 WRITE_SECURE_SETTINGS，
        // 用 su 授权可能阻塞，放到后台线程，避免启动或首次点开关时卡住 UI。
        withContext(Dispatchers.IO) {
            repo.ensureSecureSettings()
            repo.syncNow()
        }
    }

    val refreshKey = session.dataRevision
    val rules = remember(refreshKey) { repo.loadRules() }
    val master = remember(refreshKey) { repo.isMasterEnabled() }
    val version = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (t: Throwable) {
            ""
        }
    }

    SmartKeyScaffold(
        title = stringResource(R.string.sk_133),
        largeTitle = stringResource(R.string.sk_133),
        subtitle = stringResource(R.string.sk_134),
        onBack = onBack,
    ) { padding, behavior ->
        HomeScreen(
            repo = repo,
            rules = rules,
            masterEnabled = master,
            onMasterChange = { enabled ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { repo.setMasterEnabled(enabled) }
                    if (ok) {
                        session.notifyDataChanged()
                    } else {
                        Toast.makeText(context, R.string.sk_135, Toast.LENGTH_LONG).show()
                    }
                }
            },
            onNewRule = { onOpenEdit(null) },
            onEditRule = { id -> onOpenEdit(id) },
            onToggleRule = { id, en ->
                scope.launch {
                    withContext(Dispatchers.IO) { repo.setEnabled(id, en) }
                    session.notifyDataChanged()
                }
            },
            onDeleteRule = { id ->
                scope.launch {
                    withContext(Dispatchers.IO) { repo.delete(id) }
                    session.notifyDataChanged()
                }
            },
            onDuplicateRule = { id ->
                scope.launch {
                    withContext(Dispatchers.IO) { repo.duplicate(id) }
                    session.notifyDataChanged()
                }
            },
            onOpenStatus = onOpenStatus,
            version = version,
            padding = padding,
            scrollBehavior = behavior,
        )
    }
}

// ---------------------------------------------------------------- 运行状态

@Composable
fun SkStatusScreen(
    session: SkNavSession,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val repo = remember { RuleRepository(context) }
    val status = remember(session.dataRevision) {
        val rules = repo.loadRules()
        ModuleStatus.detect(context, rules.size)
    }
    SmartKeyScaffold(
        title = stringResource(R.string.sk_139),
        onBack = onBack,
    ) { padding, behavior ->
        SmartKeyScaffoldContent(padding, behavior) {
            StatusScreenContent(status)
        }
    }
}

// ---------------------------------------------------------------- 条件类型选择

@Composable
fun SkConditionPickerScreen(
    onBack: () -> Unit,
    onPick: (ConditionType) -> Unit,
    onPickAppCondition: (ConditionType) -> Unit,
) {
    SmartKeyScaffold(
        title = stringResource(R.string.sk_090),
        onBack = onBack,
    ) { padding, behavior ->
        SmartKeyScaffoldContent(padding, behavior) {
            ConditionTypePickerContent(
                onPick = onPick,
                onPickAppCondition = onPickAppCondition,
            )
        }
    }
}

// ---------------------------------------------------------------- 应用选择

@Composable
fun SkAppPickerScreen(
    initialSelected: List<String>,
    pinSelected: Boolean,
    onBack: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    val haptics = rememberSkHaptics()
    // ArrayList 可被 rememberSaveable 自动保存；对外仍按 Set 语义使用。
    var selected by rememberSaveable {
        mutableStateOf(ArrayList(initialSelected.distinct()))
    }
    val selectedSet = selected.toSet()
    SmartKeyScaffold(
        title = stringResource(R.string.sk_140),
        onBack = onBack,
        bottomBar = {
            Card(
                modifier = Modifier.fillMaxWidth(),
                pressFeedbackType = PressFeedbackType.None,
            ) {
                Button(
                    onClick = {
                        haptics.clickPrimary()
                        onConfirm(selected.toList())
                    },
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(stringResource(R.string.sk_141), color = MiuixTheme.colorScheme.onPrimary)
                }
            }
        },
    ) { padding, behavior ->
        // 独立窗口时代页面底色由 Window 提供；并入 NavDisplay 后页面必须自己铺满不透明背景，
        // 否则转场或停稳时都会透出栈中下一层页面。
        val appPickerBackdrop = LocalSkBackdrop.current
        Box(
            Modifier
                .fillMaxSize()
                .then(if (appPickerBackdrop != null) Modifier.layerBackdrop(appPickerBackdrop) else Modifier)
                .hyperSkBackground(),
        ) {
            AppPickerScreen(
            selected = selectedSet,
            onToggle = { pkg ->
                haptics.tick()
                selected = if (pkg in selectedSet) {
                        ArrayList(selected.filter { it != pkg })
                    } else {
                        ArrayList(selected + pkg)
                    }
                },
                padding = padding,
                scrollBehavior = behavior,
                pinSelected = pinSelected,
            )
        }
    }
}

// ---------------------------------------------------------------- 规则编辑

private class RuleSaver(private val fallback: Rule) : Saver<Rule, String> {
    override fun restore(value: String): Rule =
        runCatching { Rule.fromJson(JSONObject(value)) }.getOrNull() ?: fallback

    override fun SaverScope.save(value: Rule): String = value.toJson().toString()
}

@Composable
fun SkEditRuleScreen(
    session: SkNavSession,
    editToken: Long,
    ruleId: String?,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onAddCondition: () -> Unit,
    onPickApps: (conditionIndex: Int, condition: Condition) -> Unit,
) {
    val context = LocalContext.current
    val repo = remember { RuleRepository(context) }
    val scope = rememberCoroutineScope()
    val haptics = rememberSkHaptics()

    val fallback = remember(ruleId) {
        (ruleId?.let { id -> repo.loadRules().firstOrNull { it.id == id } })
            ?: Rule(id = repo.newId(), name = "", enabled = true)
    }
    val draftState = rememberSaveable(ruleId, stateSaver = RuleSaver(fallback)) {
        mutableStateOf(fallback)
    }
    // 进页面时的草稿快照：退出时与当前草稿比较，不一致就弹「放弃修改？」。
    val baselineJson = rememberSaveable(ruleId) { draftState.value.toJson().toString() }
    val saving = remember { mutableStateOf(false) }
    val overlayOpen = remember { mutableStateOf(false) }
    val leaveConfirm = remember { mutableStateOf(false) }

    // 从「添加状态条件」/「选择应用」返回时，把结果合并进草稿。
    LaunchedEffect(session.pendingCondition) {
        val condition = session.pendingCondition ?: return@LaunchedEffect
        draftState.value = draftState.value.copy(
            conditions = draftState.value.conditions + condition,
        )
        session.pendingCondition = null
    }
    LaunchedEffect(session.pendingAppPick) {
        val result = session.pendingAppPick ?: return@LaunchedEffect
        if (result.editToken == editToken) {
            val state = draftState.value
            if (state.conditions.getOrNull(result.appIndex) != null) {
                draftState.value = state.copy(
                    conditions = state.conditions.mapIndexed { i, c ->
                        if (i == result.appIndex) c.copy(packages = result.packages) else c
                    },
                )
            }
        }
        session.pendingAppPick = null
    }

    val isNew = ruleId == null
    val title = stringResource(if (isNew) R.string.sk_072 else R.string.sk_136)
    val dirty = draftState.value.toJson().toString() != baselineJson
    // 顶栏返回与系统返回键走同一套判断：脏了先问，干净直接退。
    val requestExit: () -> Unit = {
        if (dirty) leaveConfirm.value = true else onBack()
    }
    // 对话框开着时把返回键让给 Miuix（它的 onDismissRequest 负责关闭）。
    // 草稿干净时不要占用 BackHandler：让返回事件落到 NavDisplay 的 PredictiveBackHandler，
    // 这样新建规则页/编辑页也能正常播放预测性返回（跟手预览上一页）。
    // 只有改了草稿（需要拦下来问「放弃修改？」）才拦截，避免预测性预览后又被丢弃确认打断。
    BackHandler(enabled = dirty && !leaveConfirm.value) { requestExit() }

    SmartKeyScaffold(
        title = title,
        largeTitle = title,
        onBack = { requestExit() },
        // 「保存」整行主色按钮占满底部一条（米家的创建/保存按钮同位置）。
        // 必须放在 Scaffold 的 bottomBar 槽里而不是浮在 Scaffold 外层：两者的差别是 z 序 ——
        // 弹窗浮层由 Scaffold 内部的 MiuixPopupHost 渲染，外层 Box 里的按钮会画在弹窗之上，
        // 把对话框底部的「删除 / 完成」挡住。
        bottomBar = {
            // 高度写死 76dp（52dp 按钮 + 上下各 12dp）：弹窗打开时只是把按钮收起来，
            // 槽位仍占同样的高度，内容不会跟着上下跳。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (!overlayOpen.value) Button(
                    onClick = {
                        if (saving.value) return@Button
                        haptics.clickPrimary()
                        val draft = draftState.value.let {
                            if (it.name.isBlank()) it.copy(name = context.getString(R.string.sk_137)) else it
                        }
                        saving.value = true
                        scope.launch {
                            // upsert 会写 Settings.Global（首次可能触发 su 授权），放后台线程；
                            // 写完再关页面，保证首页读到的一定是已落盘的数据。
                            withContext(Dispatchers.IO) { repo.upsert(draft) }
                            saving.value = false
                            onSaved()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(
                        text = stringResource(R.string.sk_138),
                        color = MiuixTheme.colorScheme.onPrimary,
                    )
                }
            }
        },
    ) { padding, behavior ->
        SmartKeyScaffoldContent(padding, behavior) {
            // 未保存退出确认放在 Scaffold 内容里，才能进 MiuixPopupHost 的浮层。
            SkDiscardChangesDialog(
                show = leaveConfirm.value,
                onDismiss = { leaveConfirm.value = false },
                onConfirm = {
                    leaveConfirm.value = false
                    onBack()
                },
            )
            EditRuleScreenContent(
                draft = draftState,
                onOverlayOpenChange = { overlayOpen.value = it },
                onAddCondition = onAddCondition,
                onPickApps = { index ->
                    draftState.value.conditions.getOrNull(index)?.let { condition ->
                        onPickApps(index, condition)
                    }
                },
            )
        }
    }
}

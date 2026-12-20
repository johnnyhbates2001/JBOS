package dev.jbos.tv.ui.sync

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.jbos.data.sync.SyncState
import dev.jbos.data.sync.SyncStep
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.theme.JbosColors

/**
 * Shows sync progress. The sync itself runs in [dev.jbos.data.sync.SyncManager]'s app-wide
 * scope; this screen only starts it and observes it.
 */
@Composable
fun SyncScreen(onFinished: () -> Unit, onEditAccount: () -> Unit) {
    val manager = LocalAppContainer.current.syncManager
    val state by manager.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        if (manager.state.value !is SyncState.Running) {
            manager.reset()
            manager.start()
        }
    }
    LaunchedEffect(state) {
        if (state is SyncState.Done) {
            manager.reset()
            onFinished()
        }
    }

    when (val s = state) {
        is SyncState.Failed -> {
            val retry = remember { FocusRequester() }
            InitialFocus(retry, key = s)
            MessageState(
                title = "Sync failed",
                message = Format.error(s.error),
                isError = true,
            ) {
                JbosButton("Retry", onClick = { manager.start() }, modifier = Modifier.focusRequester(retry))
                JbosButton("Edit account", onClick = onEditAccount)
            }
        }
        is SyncState.Running -> SyncProgress(s)
        else -> SyncProgress(SyncState.Running(SyncStep.LIVE_CATEGORIES, 0))
    }
}

@Composable
private fun SyncProgress(state: SyncState.Running) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(560.dp)) {
            Text("Syncing your catalog", style = MaterialTheme.typography.headlineMedium)
            Text(
                "This can take a minute on large providers. Later syncs keep your current catalog until they finish.",
                style = MaterialTheme.typography.bodyMedium,
                color = JbosColors.Muted,
                modifier = Modifier.padding(top = 8.dp, bottom = 28.dp),
            )
            LinearProgressIndicator(
                progress = { (state.stepIndex + 0.5f) / state.totalSteps },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = JbosColors.Accent,
                trackColor = JbosColors.SurfaceHigh,
            )
            Spacer(Modifier.height(24.dp))
            SyncStep.entries.forEach { step ->
                val status = when {
                    step.ordinal < state.stepIndex -> StepStatus.Done
                    step == state.step -> StepStatus.Active
                    else -> StepStatus.Pending
                }
                StepRow(step.label, status, if (step == state.step && state.itemsInStep > 0) Format.count(state.itemsInStep) else null)
            }
        }
    }
}

private enum class StepStatus { Done, Active, Pending }

@Composable
private fun StepRow(label: String, status: StepStatus, count: String?) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            when (status) {
                StepStatus.Done -> Box(Modifier.size(12.dp).background(JbosColors.Success, CircleShape))
                StepStatus.Active -> CircularProgressIndicator(Modifier.size(20.dp), color = JbosColors.Accent, strokeWidth = 2.dp)
                StepStatus.Pending -> Box(Modifier.size(10.dp).background(JbosColors.SurfaceHigh, CircleShape))
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            color = if (status == StepStatus.Pending) JbosColors.Muted else JbosColors.OnBackground,
            modifier = Modifier.weight(1f),
        )
        if (count != null) Text(count, style = MaterialTheme.typography.titleMedium, color = JbosColors.Muted)
    }
}

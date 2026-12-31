package app.softfog.tbdm.remote

import app.softfog.core.update.ShizukuStatus
import app.softfog.core.update.UpdateState
import kotlinx.serialization.Serializable

/**
 * The host's in-app updater as an attached device sees it (D-116), sent in `info`. [offered] is
 * the tag of the build the host's updater offers, [label] its name for people; [status] says in
 * words what the updater is doing, null when idle; [busy] while a check or install runs;
 * [needsTap] while Android waits for someone to confirm on the host; [silent] is Shizuku's state on
 * the host in words, for the "Install updates silently" row (null from an older host).
 */
@Serializable
data class HostUpdate(
    val offered: String? = null,
    val label: String? = null,
    val status: String? = null,
    val busy: Boolean = false,
    val needsTap: Boolean = false,
    val silent: String? = null,
) {
    companion object {
        /** Request texts of [Op.UPDATE]. */
        const val CHECK = "check"
        const val INSTALL = "install:"
        const val CANCEL = "cancel"

        /** Pure, unit-tested: the host's updater state in words for the attached device. [problem] is why a ready Shizuku wasn't used after all. */
        fun of(state: UpdateState, offeredTag: String?, offeredLabel: String?, host: String, silentOn: Boolean = false, shizuku: ShizukuStatus? = null, problem: String? = null): HostUpdate {
            val status = when (state) {
                UpdateState.Idle -> null
                UpdateState.Checking -> "Checking for updates"
                UpdateState.Preparing -> "Getting ready to update"
                is UpdateState.Downloading -> "Downloading the update" + if (state.total > 0) " · ${state.done * 100 / state.total}%" else ""
                UpdateState.Installing -> "Tap Update on $host to finish" + ((problem ?: whyTap(silentOn, shizuku))?.let { " ($it)" } ?: "")
                UpdateState.InstallingSilently -> "Installing silently on $host (Shizuku); it restarts in a moment"
                UpdateState.NeedsInstallPermission -> "Allow TBxDM to install apps on $host first (Install unknown apps)"
                is UpdateState.Failed -> state.message
            }
            return HostUpdate(offeredTag, offeredLabel, status, busy = state is UpdateState.Checking || state.active, needsTap = state == UpdateState.Installing, silent = shizuku?.let(::shizukuText))
        }

        /** The reply to a started update: whether someone has to tap on the host, and why. */
        fun started(label: String, host: String, silentOn: Boolean, shizuku: ShizukuStatus?): String =
            "Updating $host to $label. " + when {
                silentOn && shizuku == ShizukuStatus.Ready -> "It installs silently with Shizuku"
                else -> "When Android asks, tap Update on $host" + (whyTap(silentOn, shizuku)?.let { " ($it)" } ?: "")
            }

        /** Why Android asks on the host; null when silent install should have worked or its state isn't known. */
        private fun whyTap(silentOn: Boolean, shizuku: ShizukuStatus?): String? = when {
            shizuku == null -> null
            !silentOn -> "silent install is off there"
            shizuku == ShizukuStatus.Ready -> null
            else -> shizukuText(shizuku)
        }

        /** Shizuku's state on a host, short enough for the strip and the Settings row. */
        fun shizukuText(s: ShizukuStatus): String = when (s) {
            ShizukuStatus.Missing -> "Shizuku isn't installed there"
            ShizukuStatus.NotRunning -> "Shizuku isn't running there"
            ShizukuStatus.Old -> "Shizuku is too old there"
            ShizukuStatus.NoPermission -> "TBxDM isn't allowed in Shizuku there"
            ShizukuStatus.Ready -> "Shizuku is ready there"
        }
    }
}

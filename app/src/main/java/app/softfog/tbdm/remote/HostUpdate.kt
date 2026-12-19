package app.softfog.tbdm.remote

import app.softfog.core.update.UpdateState
import kotlinx.serialization.Serializable

/**
 * The host's in-app updater as an attached device sees it (D-116), sent in `info`. [offered] is
 * the tag of the build the host's updater offers, [label] its name for people; [status] says in
 * words what the updater is doing, null when idle; [busy] while a check or install runs;
 * [needsTap] while Android waits for someone to confirm on the host.
 */
@Serializable
data class HostUpdate(
    val offered: String? = null,
    val label: String? = null,
    val status: String? = null,
    val busy: Boolean = false,
    val needsTap: Boolean = false,
) {
    companion object {
        /** Request texts of [Op.UPDATE]. */
        const val CHECK = "check"
        const val INSTALL = "install:"
        const val CANCEL = "cancel"

        /** Pure, unit-tested: the host's updater state in words for the attached device. */
        fun of(state: UpdateState, offeredTag: String?, offeredLabel: String?, host: String): HostUpdate {
            val status = when (state) {
                UpdateState.Idle -> null
                UpdateState.Checking -> "Checking for updates"
                UpdateState.Preparing -> "Getting ready to update"
                is UpdateState.Downloading -> "Downloading the update" + if (state.total > 0) " · ${state.done * 100 / state.total}%" else ""
                UpdateState.Installing -> "Tap Update on $host to finish"
                UpdateState.InstallingSilently -> "Installing silently on $host (Shizuku); it restarts in a moment"
                UpdateState.NeedsInstallPermission -> "Allow TBxDM to install apps on $host first (Install unknown apps)"
                is UpdateState.Failed -> state.message
            }
            return HostUpdate(offeredTag, offeredLabel, status, busy = state is UpdateState.Checking || state.active, needsTap = state == UpdateState.Installing)
        }
    }
}

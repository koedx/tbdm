package app.softfog.tbdm.remote

import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.download.RunState
import app.softfog.tbdm.download.Waiting

/**
 * The host's run as this device's screens show a run (D-109): the strip, Start/Pause and the
 * progress fill read [RunState] whichever session is open. Per-file problems stay on the host;
 * their number shows in the message.
 */
fun RemoteRun.toRunState(): RunState = RunState(
    running = running,
    index = index,
    count = count,
    current = current?.let { QueueItemEntity(it.torrent, it.file, 0, currentPath ?: "", total) },
    done = done,
    total = total,
    bytesPerSecond = bytesPerSecond,
    etaSeconds = etaSeconds,
    finished = finished,
    message = message ?: if (problems > 0) "$problems file(s) need attention on the host" else null,
    paused = paused,
    waiting = waiting?.let { Waiting(Waiting.Kind.Hold, waitingUntil, it) },
)

/** Why an action isn't available on an attached session yet (D-112), in words for the snackbar. */
fun comingIn071(host: String) = "Not in sessions yet (coming in TBxDM 0.7.1): do this on $host for now"

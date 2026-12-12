package app.softfog.tbdm.remote

import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.download.RunState
import app.softfog.tbdm.download.Waiting
import kotlinx.coroutines.launch

/**
 * The host's run as this device's screens show a run (D-110): the strip, Start/Pause and the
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

/**
 * How the view model and its controllers on an attached session reach the host (D-114): actions
 * go to the host's session controller, and what it reports back for this device arrives in [control].
 */
class HostLink(
    /** The host's name, for messages. */
    val name: () -> String,
    val act: suspend (Act) -> Reply,
    val control: kotlinx.coroutines.flow.StateFlow<ControlState?>,
) {
    /**
     * Sends [a] in [scope]. The host's own messages about it arrive as notices; a refusal without
     * one is said here. [then] gets the reply.
     */
    fun send(scope: kotlinx.coroutines.CoroutineScope, say: (String) -> Unit, a: Act, then: suspend (Reply) -> Unit = {}) {
        scope.launch {
            val r = act(a)
            when {
                r.message != null -> say(r.message)
                !r.ok -> say("${name()} didn't do it")
            }
            then(r)
        }
    }

    /** Says that [what] is done on the host itself. */
    fun onHost(say: (String) -> Unit, what: String) = say("$what runs on ${name()} itself")

    companion object {
        fun of(client: RemoteClient) = HostLink({ client.peer.value.display }, { client.act(it) }, client.control)
    }
}

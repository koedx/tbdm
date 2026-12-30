package app.softfog.tbdm.remote

import android.content.Context
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.data.TreePaths
import app.softfog.tbdm.api.Redact
import app.softfog.tbdm.log.AppLog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Base64

/**
 * Queues files of this device's own TorBox account on a host (D-122, spec 19-private-jobs.md,
 * Credentials): this device asks TorBox for each link itself and sends only the links, so its key
 * never leaves it. A private job also gets its data key and its sealed manifest, built here from
 * this person's bundle key; the host sees neither names nor torrents.
 */
class GuestSender(private val context: Context, private val graph: AppGraph) {
    /** A file of this device's Library. */
    data class Pick(val torrentId: Long, val fileId: Long, val torrentName: String, val path: String, val size: Long)

    /** What happened, for the snackbar (never silent). */
    suspend fun send(peer: Peer, picks: List<Pick>, private: Boolean, progress: (String) -> Unit): String {
        if (picks.isEmpty()) return "Nothing selected"
        val profile = graph.profiles.activeProfile.first() ?: return "No TorBox account on this device"
        val repo = graph.library(profile)
        val bundle = if (private) graph.privateKeys.bundle() else null
        val now = PeerStore.now()
        val jobs = ArrayList<GuestJob>()
        val sent = ArrayList<Pair<Pick, String>>()
        for ((i, p) in picks.withIndex()) {
            progress("Getting download links ${i + 1}/${picks.size}")
            val link = try {
                repo.downloadUrl(p.torrentId, p.fileId)
            } catch (e: Exception) {
                AppLog.e("Private", e) { "Couldn't get a link for ${p.path}" }
                return "Couldn't get a download link for ${p.path.substringAfterLast('/')}: ${Redact.text(e.message ?: e.javaClass.simpleName)}. Nothing was sent."
            }
            // TorBox's own path: the display name would become a folder on the host.
            val name = repo.file(p.torrentId, p.fileId)?.path ?: TreePaths.of(p.torrentName, p.path)
            jobs += if (bundle != null) {
                val id = PrivateBlob.newId()
                val manifest = PrivateBlob.Manifest(p.torrentName, name, p.torrentId, p.fileId, p.size, profile.id, now)
                GuestJob(
                    p.torrentId, p.fileId, p.size, true, link,
                    key = Base64.getEncoder().encodeToString(PrivateBlob.dataKey(bundle, id)),
                    id = PrivateBlob.hex(id),
                    trailer = Base64.getEncoder().encodeToString(PrivateBlob.trailer(bundle, id, manifest)),
                )
            } else GuestJob(p.torrentId, p.fileId, p.size, false, link, path = name)
            sent += p to name
        }
        progress("Connecting to ${peer.display}")
        val open = graph.sessions.current.value?.takeIf { it.peer.value.id == peer.id }
        val client = open ?: RemoteClient(peer, graph.peers, graph.sessions.discovery, context.applicationContext).also { it.start() }
        try {
            val state = withTimeoutOrNull(30_000) { client.state.first { it == ConnState.Connected || it is ConnState.Failed || it is ConnState.Pairing } }
            when (state) {
                ConnState.Connected -> Unit
                is ConnState.Failed -> return "Couldn't reach ${peer.display}: ${state.why}"
                is ConnState.Pairing -> return "Pair with ${peer.display} first: open it from ☰"
                else -> return "Couldn't reach ${peer.display}; is it hosting?"
            }
            if (client.role.value == Role.Viewer) return "View only on ${peer.display}: it doesn't take files from this device"
            progress("Sending ${jobs.size} file(s) to ${peer.display}")
            val reply = client.guestAdd(jobs)
            if (reply.ok) {
                val fp = client.peer.value.fp
                graph.sentJobs.add(sent.map { (p, name) -> SentJobs.Sent(fp, p.torrentId, p.fileId, name, p.size, private, profile.id, now) })
                AppLog.i("Private") { "Queued ${jobs.size} file(s) on ${peer.display}" + if (private) ", private" else "" }
            }
            return reply.message ?: if (reply.ok) "Queued on ${peer.display}" else "${peer.display} didn't take them"
        } finally {
            if (open == null) client.close()
        }
    }
}

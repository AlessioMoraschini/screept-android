package com.amdesigndevelopment.screept

import android.content.Context
import screept.crypter.group.GroupNode
import screept.crypter.link.LinkInvite
import screept.crypter.link.LinkSessionManager
import screept.crypter.link.LinkTrouble
import screept.crypter.link.server.ServerException
import java.io.IOException
import java.net.ConnectException

/** The engine speaks English: its messages in the language of the phone. One that is not known is shown as it is. */
object Problems {
    const val CLOSED = "The chat is closed"

    private val known = listOf(
        CLOSED to R.string.err_closed,
        GroupNode.STILL_LISTED to R.string.group_still_listed,
        "Not a ScreepT invite" to R.string.err_bad_prefix,
        "The invite is damaged" to R.string.err_damaged,
        "The invite is incomplete" to R.string.err_incomplete,
        "The invite has a typo" to R.string.err_typo,
        "The invite has expired" to R.string.err_expired,
        "This is your own invite" to R.string.err_own,
        "The invite has no address" to R.string.err_no_address,
        "This is not a group invite" to R.string.err_not_group,
        "Could not connect to the inviter" to R.string.err_inviter,
        "You already have this group" to R.string.err_have_group,
        "The group is full" to R.string.err_group_full,
        "You are not a member of" to R.string.err_not_in_that,
        "No key yet" to R.string.err_no_key,
        "This is not a join request" to R.string.err_not_request,
        "Not connected" to R.string.err_not_connected,
        "Message too long" to R.string.err_too_long,
        "Relay address must be" to R.string.err_relay_address,
        "The server is busy" to R.string.server_busy,
        "Wrong password" to R.string.wrong_password,
        "Not a ScreepT backup" to R.string.backup_err_other,
        "Damaged backup" to R.string.backup_err_damaged,
        "This backup was made by a newer ScreepT" to R.string.backup_err_newer,
        "a message could not be verified" to R.string.err_unverified,
        "Not a link state file" to R.string.err_state_damaged,
        Archive.NOT_READ to R.string.err_chat_unread,
        "Cannot write the file" to R.string.err_write,
        "Cannot read content:" to R.string.err_read,
        "Cannot read the file" to R.string.err_read,
        "Damaged file" to R.string.err_file_damaged,
        "ENOSPC" to R.string.err_full,
        "No space left" to R.string.err_full,
        "The site answered" to R.string.err_site,
        // the engine, then the texts of Android itself: last, a sentence of ours may carry one of them inside
        "The server cannot be reached" to R.string.err_unreachable,
        "Unable to resolve host" to R.string.err_unreachable,
        "Failed to connect to" to R.string.err_unreachable,
        "failed to connect to" to R.string.err_unreachable,
        "Network is unreachable" to R.string.err_unreachable,
        "timed out" to R.string.err_unreachable,
        "timeout" to R.string.err_unreachable,
    )

    internal fun textOf(message: String): Int? = known.firstOrNull { message.contains(it.first) }?.second

    fun text(context: Context, message: String): String = textOf(message)?.let { context.getString(it) } ?: message

    /** What the server said to an invite by name, in words */
    fun named(context: Context, e: Exception, name: String): String = when ((e as? ServerException)?.code()) {
        "unknown_user" -> context.getString(R.string.name_unknown, name)
        "no_name" -> context.getString(R.string.name_missing)
        "own_name" -> context.getString(R.string.name_own)
        "old_server" -> context.getString(R.string.name_old_server)
        "access_code" -> context.getString(R.string.code_needed)
        else -> text(context, e.message ?: e.toString())
    }

    /** The meeting at the server failed: only it can say why */
    internal fun serverReason(e: Exception): Int? {
        if (LinkSessionManager.isCodeNeeded(e)) return R.string.code_needed
        return when ((e as? LinkTrouble.JoinException)?.trouble()) {
            LinkTrouble.OTHER_SERVER -> R.string.join_other_server
            LinkTrouble.SERVER_PROBLEM -> R.string.join_server_problem
            LinkTrouble.NOBODY_AT_SERVER -> R.string.join_nobody_at_server
            else -> null
        }
    }

    /** Why an invite could not be used and what to do about it, in words; null when all that is known is the message */
    fun join(context: Context, e: Exception, invite: String, transport: Transport): String? {
        serverReason(e)?.let { return context.getString(it) }
        val parsed = try { LinkInvite.parse(invite.trim()) } catch (_: Exception) { return null }
        return joinReason(e, parsed.isBehindNat, parsed.hints(), transport)?.let { context.getString(it, context.getString(R.string.route_switch)) }
    }

    internal fun joinReason(e: Exception, relay: Boolean, addresses: List<String>, transport: Transport): Int? {
        if (relay || e.message?.startsWith("Could not connect to the inviter") != true) return null
        val last = e.cause ?: return null
        // a call that got no answer carries the error of the network inside; one that was answered and dropped does not
        val network = (last as? IOException)?.cause ?: return R.string.join_not_recognized
        val near = addresses.all { home.containsMatchIn(it) }
        return when {
            transport == Transport.NONE -> R.string.join_no_network
            transport == Transport.MOBILE && near -> R.string.join_mobile
            near && network is ConnectException && network.message.orEmpty().contains("refused", true) -> R.string.join_closed
            else -> R.string.join_no_answer
        }
    }

    /** Addresses that exist only inside a home or an office */
    private val home = Regex("^(10\\.|192\\.168\\.|172\\.(1[6-9]|2[0-9]|3[01])\\.)")
}

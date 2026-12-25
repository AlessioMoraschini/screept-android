package com.amdesigndevelopment.screept

import android.content.Context
import screept.crypter.group.GroupNode

/** The engine speaks English: its messages in the language of the phone. One that is not known is shown as it is. */
object Problems {
    private val known = listOf(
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
        "Wrong password" to R.string.wrong_password,
        "a message could not be verified" to R.string.err_unverified,
    )

    fun text(context: Context, message: String): String =
        known.firstOrNull { message.contains(it.first) }?.let { context.getString(it.second) } ?: message
}

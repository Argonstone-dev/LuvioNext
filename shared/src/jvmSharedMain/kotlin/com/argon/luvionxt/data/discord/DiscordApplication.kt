package com.argon.luvionxt.data.discord

/**
 * ReChord's own Discord application, shared by the phone and desktop presence.
 *
 * Discord reads more off this id than the code suggests. The local socket on
 * the desktop titles the activity with the application's registered name, some
 * Discord surfaces do the same for a gateway activity that carries it, and an
 * activity with no `large_image` shows the application's icon. Both come from
 * the developer portal entry, so the name there has to stay "ReChord".
 */
object DiscordApplication {
    const val ID = "1581905664471732328"
}

package app.kotibot.mellon

import android.app.Activity
import android.app.role.RoleManager
import android.content.SharedPreferences
import androidx.core.content.edit

private const val ASKED = "askedHome"

/** Ask once per install, and only where the role exists and is not already ours. */
internal fun shouldAskForHome(available: Boolean, held: Boolean, asked: Boolean): Boolean =
    available && !held && !asked

/** Shows the system's "set as home app" dialog, so Mellon opens after a restart. */
internal fun Activity.askToBeHome(prefs: SharedPreferences) {
    val roles = getSystemService(RoleManager::class.java)
    if (!shouldAskForHome(
            roles.isRoleAvailable(RoleManager.ROLE_HOME),
            roles.isRoleHeld(RoleManager.ROLE_HOME),
            prefs.getBoolean(ASKED, false),
        )
    ) return
    prefs.edit { putBoolean(ASKED, true) }
    startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 0)
}

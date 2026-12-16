package com.connor.agentmessenger.data

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/**
 * Whether this app currently holds the system digital-assistant role — the
 * thing that decides what a power-button hold / assistant gesture launches.
 * Holding the role can't be set programmatically; the system picker dialog
 * (API 29+) or the default-apps settings screen (older) is the only path.
 */
object AssistantRole {

    /** True when this app IS the current digital assistant. Always false on
     *  API < 29 (RoleManager doesn't exist there; the manifest intent-filter
     *  still makes the app selectable via the default-apps screen). */
    fun isHeld(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val rm = context.getSystemService(RoleManager::class.java) ?: return false
        return runCatching { rm.isRoleHeld(RoleManager.ROLE_ASSISTANT) }.getOrDefault(false)
    }

    /** Open the system role-request dialog for the assistant role (API 29+),
     *  or the default-apps settings screen on older builds. No-op on failure. */
    fun request(context: Context) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(RoleManager::class.java) ?: return
                context.startActivity(
                    Intent(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } else {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
}

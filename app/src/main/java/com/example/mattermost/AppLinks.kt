package com.example.mattermost

import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Whether Android still opens chat links in the browser. The server has no assetlinks.json for this app, so
 * since Android 12 the user has to allow its links under "Open by default".
 */
internal fun chatLinksNeedApproval(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    val manager = context.getSystemService(DomainVerificationManager::class.java) ?: return false
    val state = runCatching { manager.getDomainVerificationUserState(context.packageName) }.getOrNull() ?: return false
    return state.hostToStateMap.values.any { it == DomainVerificationUserState.DOMAIN_STATE_NONE }
}

internal fun openLinkSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    runCatching {
        context.startActivity(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:${context.packageName}")))
    }
}

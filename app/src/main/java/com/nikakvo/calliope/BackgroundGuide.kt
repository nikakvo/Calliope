// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Real state of what lets Calliope keep reading with the screen off. */
object BackgroundAccess {
    enum class Autostart { ON, OFF, UNKNOWN, NONE }

    /** MIUI / HyperOS AppOps operation "Autostart" (not in the Android SDK). */
    private const val MIUI_OP_AUTOSTART = 10008

    /** Known OEM Autostart screens; only the ones that exist on this phone are offered. */
    private val autostartScreens = listOf(
        ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        ComponentName("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
        ComponentName("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"),
        ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
        ComponentName("com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity"),
    )

    fun batteryExempt(ctx: Context): Boolean =
        (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)

    /** The standard "Allow to run in the background" dialog (all phones). */
    @SuppressLint("BatteryLife")
    fun batteryIntent(ctx: Context): Intent {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
        return if (ctx.packageManager.resolveActivity(direct, 0) != null) direct
        else Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    }

    fun autostartIntent(ctx: Context): Intent? = autostartScreens.asSequence()
        .map { Intent().setComponent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        // Intent.resolveActivity returns an explicit component without checking it exists
        .firstOrNull { ctx.packageManager.resolveActivity(it, 0) != null }

    /**
     * Autostart: read from the MIUI AppOps operation on Xiaomi phones; other phones have no
     * readable state (UNKNOWN), phones without an Autostart screen give NONE.
     */
    fun autostart(ctx: Context): Autostart {
        val screen = autostartIntent(ctx) ?: return Autostart.NONE
        if (screen.component?.packageName != "com.miui.securitycenter") return Autostart.UNKNOWN
        return when (miuiOpMode(ctx)) {
            AppOpsManager.MODE_ALLOWED -> Autostart.ON
            AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED -> Autostart.OFF
            else -> Autostart.UNKNOWN
        }
    }

    /** Raw mode of the MIUI Autostart operation, or null when it cannot be read. */
    fun miuiOpMode(ctx: Context): Int? = try {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val m = AppOpsManager::class.java.getMethod("checkOpNoThrow", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java)
        m.invoke(ops, MIUI_OP_AUTOSTART, ctx.applicationInfo.uid, ctx.packageName) as Int
    } catch (e: Throwable) {
        null
    }

    fun appInfoIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** Polls the real state while shown (the user changes it in system screens and comes back). */
@Composable
private fun rememberBackgroundState(): Pair<Boolean, BackgroundAccess.Autostart> {
    val ctx = LocalContext.current
    var battery by remember { mutableStateOf(BackgroundAccess.batteryExempt(ctx)) }
    var autostart by remember { mutableStateOf(BackgroundAccess.autostart(ctx)) }
    LaunchedEffect(Unit) {
        while (true) {
            battery = BackgroundAccess.batteryExempt(ctx)
            autostart = BackgroundAccess.autostart(ctx)
            delay(1500)
        }
    }
    return battery to autostart
}

private fun autostartLine(a: BackgroundAccess.Autostart) = when (a) {
    BackgroundAccess.Autostart.ON -> "Allowed"
    BackgroundAccess.Autostart.OFF -> "Not allowed"
    BackgroundAccess.Autostart.UNKNOWN -> "Cannot be checked on this phone"
    BackgroundAccess.Autostart.NONE -> null
}

@Composable
private fun StateLine(label: String, value: String, ok: Boolean?) {
    val c = C.colors
    val col = when (ok) { true -> c.green; false -> c.orange; null -> c.textSecondary }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Dot(col, 8.dp)
        Text(label, color = c.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(value, color = col, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun StateLines(battery: Boolean, autostart: BackgroundAccess.Autostart) {
    StateLine("Battery optimization", if (battery) "Not restricted" else "Restricted", battery)
    autostartLine(autostart)?.let { StateLine("Autostart", it, when (autostart) { BackgroundAccess.Autostart.ON -> true; BackgroundAccess.Autostart.OFF -> false; else -> null }) }
}

@Composable
private fun BackgroundButtons(battery: Boolean, autostart: BackgroundAccess.Autostart) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!battery) Pill("Allow running in the background", style = PillStyle.TONAL, onClick = {
            ctx.startActivity(BackgroundAccess.batteryIntent(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        })
        if (autostart == BackgroundAccess.Autostart.OFF || autostart == BackgroundAccess.Autostart.UNKNOWN) {
            Pill("Open Autostart settings", onClick = {
                val i = BackgroundAccess.autostartIntent(ctx)
                try { ctx.startActivity(i ?: BackgroundAccess.appInfoIntent(ctx)) } catch (e: Exception) { ctx.startActivity(BackgroundAccess.appInfoIntent(ctx)) }
            })
        }
        LinkText("App info (battery saver, restrictions)", { ctx.startActivity(BackgroundAccess.appInfoIntent(ctx)) })
    }
}

private fun allOk(battery: Boolean, autostart: BackgroundAccess.Autostart) =
    battery && autostart != BackgroundAccess.Autostart.OFF && autostart != BackgroundAccess.Autostart.UNKNOWN

/** Shown once, at the first start. */
@Composable
fun BackgroundGuideScreen(onDone: () -> Unit) {
    val c = C.colors
    val (battery, autostart) = rememberBackgroundState()
    SubScreen("Welcome to Calliope", onBack = null) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(64.dp, 18.dp, glow = true)
                Spacer(Modifier.width(16.dp))
                Text("Reading with the screen off", color = c.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "Reader apps send Calliope one sentence after another. When the screen is off, the phone's battery saver can " +
                    "pause or stop Calliope between sentences, and reading stalls. Allowing Calliope to run in the background " +
                    "keeps reading smooth. Calliope uses the CPU only while it speaks.",
                color = c.textSecondary, fontSize = 15.sp, lineHeight = 22.sp,
            )
            val ok = allOk(battery, autostart)
            CCard(outline = (if (ok) c.green else c.orange).copy(alpha = 0.6f)) {
                CardTitle("Background reading", if (ok) c.green else c.orange)
                StateLines(battery, autostart)
                BackgroundButtons(battery, autostart)
            }
            Spacer(Modifier.height(4.dp))
            GradientButton("Continue", onDone, modifier = Modifier.fillMaxWidth())
            Secondary("You can change this later in Settings.")
        }
    }
}

/** Settings card with the live state (stays, never nags): green outline when all is fine. */
@Composable
fun BackgroundStatusCard() {
    val c = C.colors
    val (battery, autostart) = rememberBackgroundState()
    val ok = allOk(battery, autostart)
    CCard(outline = (if (ok) c.green else c.orange).copy(alpha = 0.6f)) {
        CardTitle("Background reading", if (ok) c.green else c.orange)
        Secondary("Smooth reading with the screen off needs Calliope to run in the background.")
        StateLines(battery, autostart)
        BackgroundButtons(battery, autostart)
    }
}

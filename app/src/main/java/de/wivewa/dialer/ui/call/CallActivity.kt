/*
 * wivewa-dialer-android - a dialer application for Android with APIs
 * Copyright (C) 2023 Jonas Lochmann
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3 of the License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see https://www.gnu.org/licenses/.
 */
package de.wivewa.dialer.ui.call

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build.VERSION
import android.os.Build.VERSION_CODES
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.getSystemService
import androidx.lifecycle.lifecycleScope
import de.wivewa.dialer.theme.WivewaDialerTheme
import de.wivewa.dialer.ui.dial.MainActivity
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class CallActivity: ComponentActivity() {
    private val model by viewModels<CallModel>()
    private var telecomManager: TelecomManager? = null

    @OptIn(FlowPreview::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (VERSION.SDK_INT >= VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        telecomManager = getSystemService()

        lifecycleScope.launch {
            model.state
                .map { it.call == null }
                .distinctUntilChanged()
                .debounce(1000)
                .collect { if (it) finish() }
        }

        setContent {
            WivewaDialerTheme {
                val state by model.state.collectAsState(initial = null)

                CallScreen(
                    call = state?.call,
                    backgroundCalls = state?.backgroundCalls ?: emptyList(),
                    audio = state?.audio,
                    onAddCall = ::onAddCall,
                    onShowExternalCallerDetails = ::onShowExternalCallerDetails,
                    executeAfterKeyguardUnlock = ::afterKeyguardUnlock,
                    getPhoneAccount = ::getPhoneAccount
                )
            }
        }
    }

    private fun onAddCall() {
        startActivity(Intent(this, MainActivity::class.java))
    }

    private fun getPhoneAccount(handle: PhoneAccountHandle): PhoneAccount = telecomManager!!.getPhoneAccount(handle)

    private fun onShowExternalCallerDetails(intent: PendingIntent) {
        afterKeyguardUnlock {
            if (VERSION.SDK_INT >= VERSION_CODES.UPSIDE_DOWN_CAKE) intent.send(
                ActivityOptions.makeBasic()
                    .also {
                        it.pendingIntentBackgroundActivityStartMode = ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    }
                    .toBundle()
            ) else intent.send()
        }
    }

    private fun afterKeyguardUnlock(action: () -> Unit) {
        val keyguardManager = getSystemService<KeyguardManager>()!!

        if (keyguardManager.isKeyguardLocked) {
            keyguardManager.requestDismissKeyguard(this, object: KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    super.onDismissSucceeded()

                    action()
                }
            })
        } else action()
    }
}

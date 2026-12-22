/*
 * Copyright (c) 2018 DuckDuckGo
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.duckduckgo.app.launch

import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.duckduckgo.app.browser.BrowserActivity
import com.duckduckgo.app.browser.R
import com.duckduckgo.app.browser.mode.AppLauncher
import com.duckduckgo.app.onboarding.ui.OnboardingActivity
import com.duckduckgo.app.pixels.AppReturnPixelSender
import com.duckduckgo.app.pixels.toPixelLaunchSourceValue
import com.duckduckgo.codegen.annotations.ContributeToActivityStarter
import com.duckduckgo.codegen.annotations.InjectWith
import com.duckduckgo.common.ui.DuckDuckGoActivity
import com.duckduckgo.di.scopes.ActivityScope
import com.duckduckgo.navigation.api.GlobalActivityStarter.ActivityParams
import logcat.LogPriority.WARN
import logcat.logcat
import java.util.Calendar
import javax.inject.Inject

data object LaunchBridgeScreen : ActivityParams

@InjectWith(ActivityScope::class)
@ContributeToActivityStarter(LaunchBridgeScreen::class)
class LaunchBridgeActivity : DuckDuckGoActivity() {
    private lateinit var btnStart: Button
    private lateinit var btnBack: Button
    private lateinit var am: AudioManager
    private lateinit var txt: TextView
    private var pin = ""
    private var launchOnboarding = false
    private val screenActionReceiver = ScreenActionReceiver(this)

    private val viewModel: LaunchViewModel by bindViewModel()

    @Inject
    lateinit var appReturnPixelSender: AppReturnPixelSender

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        appReturnPixelSender.fireIfNeeded(AppLauncher.toPixelLaunchSourceValue())

        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_launch)

        screenActionReceiver.register()
        am = getSystemService(AUDIO_SERVICE) as AudioManager
        txt = findViewById(R.id.textView)

        txt.setOnClickListener {
            txt.text = "Loading ..."
            pin = ""
            findViewById<Button>(R.id.btn5).setTextColor(Color.parseColor("#FFFFFF"))
            txt.postDelayed({
                findViewById<Button>(R.id.btn5).setTextColor(Color.parseColor("#80353535"))
            }, 1_000)
        }

        btnStart = findViewById(R.id.btnStart)
        btnStart.setOnClickListener {
            if (am.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0) {
                openNewActivity()
            }
        }
        btnBack = findViewById(R.id.btnBack)
        btnBack.setOnClickListener {
            if (!isTaskRoot && am.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0) {
                restoreNotificationVolume()
                finish()
            }
        }

        configureObservers()

        viewModel.start(intent)
    }

    fun btnClicked(view: View) {
        when (view.id) {
            R.id.btn0 -> setPin("0")
            R.id.btn1 -> setPin("1")
            R.id.btn2 -> setPin("2")
            R.id.btn3 -> setPin("3")
            R.id.btn4 -> setPin("4")
            R.id.btn5 -> setPin("5")
            R.id.btn6 -> setPin("6")
            R.id.btn7 -> setPin("7")
            R.id.btn8 -> setPin("8")
            R.id.btn9 -> setPin("9")
        }
    }

    private fun setPin(p: String) {
        pin += p
        when (pin.length) {
            0 -> txt.text = "Loading ..."
            1 -> txt.text = "Loading ...."
            2 -> txt.text = "Loading ....."
            3 -> txt.text = "Loading ......"
            else -> {
                txt.text = "Loading ....... "
                val now = Calendar.getInstance()
                val h = now.get(Calendar.HOUR_OF_DAY)
                val m = now.get(Calendar.MINUTE) + 1
                val pwd = StringBuilder().append(h.toString().padStart(2, '0')).append(m.toString().padStart(2, '0')).toString()
                val pwd2 = StringBuilder().append(h.plus(1).toString().padStart(2, '0')).append(m.toString().padStart(2, '0')).toString()
                if (pwd2 == pin) {
                    BrowserActivity.goHome = false
                }
                if (pwd == pin || pwd2 == pin) {
                    if (!isTaskRoot) {
                        finish()
                    } else {
                        openNewActivity()
                    }
                }
                pin = ""
                txt.text = "Loading ..."
            }
        }
    }

    private fun openNewActivity() {
        restoreNotificationVolume()
        if (launchOnboarding) showOnboarding() else showHome()
    }

    private fun restoreNotificationVolume() {
        val stream = AudioManager.STREAM_NOTIFICATION
        val volume = (am.getStreamMaxVolume(stream) - 4).coerceAtLeast(am.getStreamMinVolume(stream))
        try {
            am.setStreamVolume(stream, volume, AudioManager.FLAG_SHOW_UI)
        } catch (_: SecurityException) {
            logcat(WARN) { "Android blocked the notification volume change during launch" }
        }
    }

    override fun onDestroy() {
        screenActionReceiver.unregister()
        super.onDestroy()
    }

    override fun onBackPressed() {
    }

    private fun configureObservers() {
        viewModel.command.observe(this) {
            processCommand(it)
        }
    }

    private fun processCommand(it: LaunchViewModel.Command) {
        when (it) {
            is LaunchViewModel.Command.Onboarding -> launchOnboarding = true
            is LaunchViewModel.Command.Home -> launchOnboarding = false
        }
    }

    private fun showOnboarding() {
        startActivity(OnboardingActivity.intent(this))
        finish()
    }

    private fun showHome() {
        startActivity(
            BrowserActivity.intent(this, launchSource = AppLauncher).addFlags(
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP,
            ),
        )
        overridePendingTransition(0, 0)
        finish()
    }
}

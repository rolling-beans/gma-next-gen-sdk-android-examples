/*
 * Copyright 2024 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.example.nextgenexample

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.common.RequestConfiguration
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * One cold-process diagnostic run, using the same two SDK calls and order as the
 * upstream sample. Keep the consent flow, report exceptions instead of crashing,
 * and do not request ads automatically.
 */
class SplashActivity : AppCompatActivity() {
  private lateinit var report: TextView
  private lateinit var runButton: Button
  private lateinit var menuButton: Button
  private val handler = Handler(Looper.getMainLooper())
  private val refreshTask = object : Runnable {
    override fun run() {
      Probe.checkCallbackDeadline()
      render()
      handler.postDelayed(this, 500L)
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val pad = (16 * resources.displayMetrics.density + 0.5f).toInt()
    val content = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(pad, pad, pad, pad)
    }
    val scroll = ScrollView(this).apply {
      addView(content, ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
      isFillViewport = true
    }
    setContentView(scroll)
    ViewCompat.setOnApplyWindowInsetsListener(content) { view, windowInsets ->
      val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() or
        WindowInsetsCompat.Type.displayCutout())
      view.setPadding(pad + insets.left, pad + insets.top,
        pad + insets.right, pad + insets.bottom)
      windowInsets
    }
    ViewCompat.requestApplyInsets(content)

    content.addView(TextView(this).apply {
      text = "NextGen SDK diagnostic"
      textSize = 23f
    })
    content.addView(TextView(this).apply {
      text = "SDK 1.7.0 | PID " + Process.myPid() +
        "\nOne run per process. Test ads only. Stop and reopen the app for another run."
      textSize = 14f
      setPadding(0, pad / 2, 0, pad / 2)
    })
    runButton = Button(this).apply {
      text = "Run SDK diagnostic"
      setOnClickListener { startProbe() }
    }
    content.addView(runButton)
    menuButton = Button(this).apply {
      text = "Open original ad examples"
      setOnClickListener {
        if (Probe.canOpenExamples) {
          startActivity(Intent(this@SplashActivity, MainActivity::class.java))
        }
      }
    }
    content.addView(menuButton)
    content.addView(Button(this).apply {
      text = "Copy diagnostic report"
      setOnClickListener {
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("NextGen diagnostic", Probe.report()))
        Toast.makeText(this@SplashActivity, "Report copied", Toast.LENGTH_SHORT).show()
      }
    })
    report = TextView(this).apply {
      textSize = 14f
      setTextIsSelectable(true)
      typeface = android.graphics.Typeface.MONOSPACE
      setPadding(0, pad, 0, 0)
    }
    content.addView(report)
    render()
  }

  override fun onResume() {
    super.onResume()
    handler.removeCallbacks(refreshTask)
    handler.post(refreshTask)
  }

  override fun onPause() {
    handler.removeCallbacks(refreshTask)
    super.onPause()
  }

  private fun render() {
    runButton.isEnabled = !Probe.started.get()
    menuButton.isEnabled = Probe.canOpenExamples
    val current = Probe.report()
    if (report.text.toString() != current) report.text = current
  }

  private fun startProbe() {
    if (!Probe.started.compareAndSet(false, true)) return
    Probe.record("RUN_START")
    render()
    try {
      val consent = GoogleMobileAdsConsentManager.getInstance(applicationContext)
      Probe.record("UMP consent requested")
      consent.gatherConsent(this) { error ->
        if (!Probe.consentCallback.compareAndSet(false, true)) return@gatherConsent
        if (error != null) Probe.record("UMP error code: " + error.errorCode)
        try {
          val allowed = consent.canRequestAds
          Probe.record("UMP canRequestAds=" + allowed)
          if (allowed) {
            runSdkProbe()
          } else {
            Probe.record("STOP: consent does not permit SDK/ad requests")
          }
        } catch (e: Exception) {
          Probe.error("UMP status", e)
        } catch (e: LinkageError) {
          Probe.error("UMP status", e)
        }
      }
    } catch (e: Exception) {
      Probe.error("UMP consent", e)
    } catch (e: LinkageError) {
      Probe.error("UMP consent", e)
    }
  }

  private fun runSdkProbe() {
    CoroutineScope(Dispatchers.IO).launch {
      Probe.beginInitialization()
      try {
        MobileAds.initialize(
          this@SplashActivity,
          InitializationConfig.Builder(APP_ID).build(),
        ) {
          Probe.onInitializationCallback()
        }
        Probe.record("initialize RETURNED normally")
      } catch (e: Exception) {
        Probe.initializationFailed()
        Probe.error("initialize", e)
        return@launch
      } catch (e: LinkageError) {
        Probe.initializationFailed()
        Probe.error("initialize", e)
        return@launch
      }

      // Preserve the upstream sequence: this call immediately follows the
      // return from initialize(), without waiting for the adapter callback.
      Probe.record("setRequestConfiguration CALL")
      try {
        MobileAds.setRequestConfiguration(
          RequestConfiguration.Builder()
            .setTestDeviceIds(listOf(Constant.TEST_DEVICE_HASHED_ID))
            .build()
        )
        Probe.configurationSucceeded()
      } catch (e: Exception) {
        Probe.error("setRequestConfiguration", e)
      } catch (e: LinkageError) {
        Probe.error("setRequestConfiguration", e)
      }
    }
  }

  private companion object {
    const val APP_ID = "ca-app-pub-3940256099942544~3347511713"
  }
}

/** Process-local observation state; no result is written into SDK or module files. */
private object Probe {
  private const val TAG = "NextGenDiag"
  private const val CALLBACK_WINDOW_MS = 15_000L
  val started = AtomicBoolean(false)
  val consentCallback = AtomicBoolean(false)
  private val createdAt = SystemClock.elapsedRealtime()
  private val lines = mutableListOf<String>()
  private var initializeAt: Long? = null
  private var initializeFailed = false
  private var callbackSeen = false
  private var deadlineReported = false
  private var configurationOk = false

  @get:Synchronized
  val canOpenExamples: Boolean
    get() = configurationOk && callbackSeen && !initializeFailed

  @Synchronized
  fun record(message: String) {
    val line = "+" + (SystemClock.elapsedRealtime() - createdAt) + " ms: " + message
    lines.add(line)
    Log.i(TAG, line)
  }

  @Synchronized
  fun beginInitialization() {
    initializeAt = SystemClock.elapsedRealtime()
    record("initialize CALL")
  }

  @Synchronized
  fun initializationFailed() {
    initializeFailed = true
  }

  @Synchronized
  fun onInitializationCallback() {
    val start = initializeAt
    val delay = if (start == null) "unknown" else
      (SystemClock.elapsedRealtime() - start).toString() + " ms"
    val late = if (deadlineReported) " (after observation window)" else ""
    callbackSeen = true
    record("initialize CALLBACK received after " + delay + late)
  }

  @Synchronized
  fun configurationSucceeded() {
    configurationOk = true
    record("setRequestConfiguration RETURNED normally")
  }

  @Synchronized
  fun checkCallbackDeadline() {
    val start = initializeAt ?: return
    if (!initializeFailed && !callbackSeen && !deadlineReported &&
      SystemClock.elapsedRealtime() - start >= CALLBACK_WINDOW_MS) {
      deadlineReported = true
      record("No initialize callback observed in 15+ seconds; not proof by itself")
    }
  }

  fun error(stage: String, e: Throwable) {
    record(stage + " THREW " + e.javaClass.simpleName + ": " + (e.message ?: "(no message)"))
    Log.w(TAG, stage + " threw", e)
  }

  @Synchronized
  fun report(): String {
    val heading = "NextGen SDK 1.7.0 | PID " + Process.myPid() + "\n"
    if (!started.get()) return heading + "Ready. Tap Run SDK diagnostic."
    val summary = "\n\nConfiguration: " + (if (configurationOk) "OK" else "not confirmed") +
      "\nCallback: " + (if (callbackSeen) "received" else "not observed")
    return heading + lines.joinToString("\n") + summary
  }
}

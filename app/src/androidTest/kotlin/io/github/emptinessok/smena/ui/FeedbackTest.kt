package io.github.emptinessok.smena.ui

import android.content.ContextWrapper
import android.content.Intent
import android.net.MailTo
import android.os.Build
import androidx.core.content.IntentCompat
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Письмо с отзывом, каким его получит почта: в журналах Android его текст закрыт крестиками. */
class FeedbackTest {
    @Test
    fun letterNamesTheVersionAndThePhone() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        lateinit var sent: Intent
        SystemScreens.feedback(object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) {
                sent = intent
            }
        })
        val letter = IntentCompat.getParcelableExtra(sent, Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SENDTO, letter.action)
        val mail = MailTo.parse(letter.dataString!!)
        assertTrue("${mail.to}", mail.to.orEmpty().endsWith("@gmail.com"))
        assertEquals("Отзыв о Wakke", mail.subject)
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        assertEquals("\n\n\nWakke $version, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}", mail.body)
    }
}

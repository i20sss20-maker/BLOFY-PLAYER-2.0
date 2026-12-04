package tv.blofy.player.ui

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import tv.blofy.player.ui.login.CodeOnlyLoginActivity

@RunWith(AndroidJUnit4::class)
class StreamUnifiedLoginApi28Test {
    private fun descendants(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()

    @Test fun allThreeModesRemainInsideOneActivity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("tv.blofy.player.v2.stream.qa", context.packageName)
        val intent = Intent(context, CodeOnlyLoginActivity::class.java).putExtra("choose_source", true)
        ActivityScenario.launch<CodeOnlyLoginActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                val root = activity.window.decorView
                fun button(vararg labels: String): Button = descendants(root).filterIsInstance<Button>()
                    .single { it.text.toString() in labels }
                fun fields() = descendants(root).filterIsInstance<EditText>().filter { it.isShown }
                val code = button("الكود", "Code")
                val xtream = button("Xtream")
                val m3u = button("M3U")
                assertTrue(code.isSelected)
                assertEquals(1, fields().size)
                fields().single().setText("12345678")
                assertTrue(xtream.performClick())
                assertTrue(xtream.isSelected)
                assertEquals(3, fields().size)
                fields().first().setText("https://fixture.example")
                assertTrue(m3u.performClick())
                assertTrue(m3u.isSelected)
                assertEquals(1, fields().size)
                assertTrue(code.performClick())
                assertEquals("12345678", fields().single().text.toString())
                assertTrue(xtream.performClick())
                assertEquals("https://fixture.example", fields().first().text.toString())
                assertFalse(activity.isFinishing)
                assertTrue(button("الاشتراكات المحفوظة", "Saved subscriptions").isShown)
                assertTrue(button("ربط CONNECT", "Link CONNECT").isShown)
            }
        }
    }
}

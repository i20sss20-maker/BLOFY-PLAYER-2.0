package tv.blofy.player.ui.guide

import android.app.Application
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=Application::class)
class InfinityHubTest {
    @Test fun sportsCategoryMatchingIsBoundedAndBilingual() {
        assertTrue(InfinitySportsActivity.isSportsCategory("AR | القنوات الرياضية"))
        assertTrue(InfinitySportsActivity.isSportsCategory("UK | SPORTS"))
        assertTrue(InfinitySportsActivity.isSportsCategory("beIN Sports HD"))
        assertFalse(InfinitySportsActivity.isSportsCategory("Movies"))
        assertFalse(InfinitySportsActivity.isSportsCategory("Sportswear shopping"))
    }
    @Test fun realRemindersRemainPrivateAndReadStateIsScoped() {
        val context=RuntimeEnvironment.getApplication()
        context.getSharedPreferences("blofy_infinity_reminders",0).edit().clear().commit()
        val now=System.currentTimeMillis()
        val first=InfinityReminderInbox.Entry(1,"owner1","profile1","stream1","Channel","Programme",now)
        InfinityReminderInbox.record(context,first)
        InfinityReminderInbox.record(context,first)
        InfinityReminderInbox.record(context,first.copy(owner="owner2"))
        InfinityReminderInbox.record(context,first.copy(profile="profile2"))
        assertEquals(1,InfinityReminderInbox.list(context,"owner1","profile1").size)
        assertTrue(InfinityReminderInbox.list(context,"owner3","profile1").isEmpty())
        InfinityReminderInbox.markRead(context,"owner1","profile1",setOf(1))
        assertTrue(InfinityReminderInbox.list(context,"owner1","profile1").single().read)
        assertFalse(InfinityReminderInbox.list(context,"owner2","profile1").single().read)
        assertFalse(InfinityReminderInbox.list(context,"owner1","profile2").single().read)
    }
}

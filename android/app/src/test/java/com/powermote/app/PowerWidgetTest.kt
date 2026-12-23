package com.powermote.app

import android.content.Context
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PowerWidgetTest {

    @Test
    fun twoButtonWidgetInflatesWithBothButtons() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val views = PowerWidgetProvider.buildViews(context)
        val inflated = views.apply(context, FrameLayout(context))
        assertNotNull(inflated)
        assertNotNull(inflated.findViewById<LinearLayout>(R.id.widget_sleep))
        assertNotNull(inflated.findViewById<LinearLayout>(R.id.widget_shutdown))
    }

    @Test
    fun fourButtonWidgetInflatesWithAllButtons() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val views = PowerWidgetFourProvider.buildViews(context)
        val inflated = views.apply(context, FrameLayout(context))
        assertNotNull(inflated)
        assertNotNull(inflated.findViewById<LinearLayout>(R.id.widget_four_sleep))
        assertNotNull(inflated.findViewById<LinearLayout>(R.id.widget_four_shutdown))
        assertNotNull(inflated.findViewById<LinearLayout>(R.id.widget_four_restart))
        assertNotNull(inflated.findViewById<LinearLayout>(R.id.widget_four_lock))
    }

    @Test
    fun widgetActionConstantsAreDistinct() {
        val actions = setOf(
            WidgetActionReceiver.ACTION_WIDGET_SLEEP,
            WidgetActionReceiver.ACTION_WIDGET_SHUTDOWN,
            WidgetActionReceiver.ACTION_WIDGET_RESTART,
            WidgetActionReceiver.ACTION_WIDGET_LOCK,
        )
        assertNotEquals(3, actions.size)
        org.junit.Assert.assertEquals(4, actions.size)
    }
}

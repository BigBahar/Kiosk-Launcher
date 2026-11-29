package com.bigbahar.kiosklauncher

import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeTest {
    @Test fun opensWithoutCrashing() {
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val root = a.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(2560, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 2560, 1600)
        assertTrue(Store(a).codeSet.not())
    }
    @Test fun codeLockout() {
        val s = Store(RuntimeEnvironment.getApplication())
        s.setCode("4821")
        assertTrue(s.tryCode("4821") is Store.Attempt.Ok)
        repeat(4) { assertTrue(s.tryCode("0000") is Store.Attempt.Bad) }
        assertTrue(s.tryCode("0000") is Store.Attempt.Locked)
        assertTrue(s.tryCode("4821") is Store.Attempt.Locked)
    }
}

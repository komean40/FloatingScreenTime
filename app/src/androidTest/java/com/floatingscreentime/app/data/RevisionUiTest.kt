package com.floatingscreentime.app.data
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.floatingscreentime.app.overlay.ContrastClockView
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RevisionUiTest {
    @Test fun monthsExcludeZeroButIncludeSubsecondAndFutureUsage() = runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="month-validation.db"
        context.deleteDatabase(name)
        val db=Room.databaseBuilder(context,ScreenTimeDatabase::class.java,name).build()
        try {
            db.usageDao().insertUsage(listOf(
                UsageInterval("zero",0,1,0,"UTC",0,"2026-01-01",0,1),
                UsageInterval("short",0,600,600,"UTC",0,"2026-02-01",0,1),
                UsageInterval("future",0,1,1,"UTC",0,"2026-12-01",0,1)))
            assertEquals(listOf("2026-02","2026-12"),db.usageDao().recordedMonths().first())
        } finally { db.close();context.deleteDatabase(name) }
    }
    @Test fun clockResizesForPhoneWidthButNotRotation() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val context=InstrumentationRegistry.getInstrumentation().targetContext
            val density=context.resources.displayMetrics.density
            val clock=ContrastClockView(context).apply { text="25:30" }
            val spec=View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED)
            fun size(widthDp: Int,heightDp: Int): Pair<Int,Int> {
                clock.updateScreenSize((widthDp*density).toInt(),(heightDp*density).toInt())
                clock.measure(spec,spec)
                return clock.measuredWidth to clock.measuredHeight
            }
            val small=size(320,640);val medium=size(360,800);val large=size(480,960)
            assertTrue(small.first<medium.first && medium.first<large.first)
            assertEquals(large,size(960,480))
            assertEquals(size(600,1000),size(1000,1400)) // Upper limit avoids giant overlays.
            assertEquals(size(200,400),size(240,500)) // Lower limit preserves legibility.
        }
    }
    @Test fun clockHasWhiteFillBlackOutlineAndTransparentBackground() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val context=InstrumentationRegistry.getInstrumentation().targetContext
            val clock=ContrastClockView(context).apply { text="00:00" }
            val spec=View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED)
            clock.measure(spec,spec);clock.layout(0,0,clock.measuredWidth,clock.measuredHeight)
            fun pixels(background: Int): IntArray {
                val bitmap=Bitmap.createBitmap(clock.width,clock.height,Bitmap.Config.ARGB_8888)
                val canvas=Canvas(bitmap);canvas.drawColor(background);clock.draw(canvas)
                val pixels=IntArray(clock.width*clock.height)
                bitmap.getPixels(pixels,0,clock.width,0,0,clock.width,clock.height)
                bitmap.recycle();return pixels
            }
            val transparent=pixels(Color.TRANSPARENT)
            assertTrue(transparent.any { Color.alpha(it)==0 })
            assertTrue(transparent.any { it==Color.WHITE })
            assertTrue(transparent.any { it==Color.BLACK })
            assertTrue(pixels(Color.WHITE).any { it==Color.BLACK })
            assertTrue(pixels(Color.BLACK).any { it==Color.WHITE })
            clock.redness=1f
            val red=pixels(Color.TRANSPARENT)
            assertTrue(red.any { it==Color.RED })
            assertFalse(red.any { it==Color.WHITE })
            clock.seeThrough=true
            assertTrue(pixels(Color.TRANSPARENT).all { it==0 })
            clock.seeThrough=false;clock.redness=0f
            assertArrayEquals(transparent,pixels(Color.TRANSPARENT))
        }
    }
}

package app.poolt

import android.app.Application
import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.poolt.core.DeviceType
import app.poolt.core.RemoteCommand
import app.poolt.ir.IrProfile
import app.poolt.ir.IrProtocolType
import app.poolt.ir.IrProfileRepository
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteEntryPointsTest {
    @get:Rule val compose = createComposeRule()

    private fun capture(name: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        Thread.sleep(500) // wait for the real Android compositor, including sheet animations
        val output = File(instrumentation.targetContext.filesDir, name)
        requireNotNull(instrumentation.uiAutomation.takeScreenshot()).let { bitmap ->
            output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }

    @Test fun actualPackagedAndroidCatalogLoadsTheEntireCommunitySupplement() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val profiles = IrProfileRepository(ctx).cached()
        val added = profiles.filter { it.id.startsWith("community:") }
        assertEquals(649, added.size)
        assertEquals(130, added.count { it.rawCommands.isNotEmpty() })
        assertTrue(added.any { it.deviceType == DeviceType.LIGHTING })
        assertTrue(added.any { it.deviceType == DeviceType.AIR_PURIFIER })
    }

    @Test fun noBrandAndUnknownDexpShowAutoSearchBeforeModelInput() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext<Application>())
        val profile = IrProfile("test","LG","Example",DeviceType.TV,38000,
            IrProtocolType.NEC,1,-1,mapOf(RemoteCommand.POWER to 1))
        compose.setContent {
            MaterialTheme(colorScheme=darkColorScheme(
                primary=androidx.compose.ui.graphics.Color(0xFFE6263E),
                onSurface=androidx.compose.ui.graphics.Color.White
            )) {
                androidx.compose.material3.Surface(color=androidx.compose.ui.graphics.Color(0xFF17171B),
                    contentColor=androidx.compose.ui.graphics.Color.White) {
                    DevicePickerContent(MainUiState(irAvailable=true,irProfiles=listOf(profile)),vm)
                }
            }
        }
        compose.onNodeWithText("Автопоиск пульта").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("ir-search").assertIsDisplayed()
        compose.onNodeWithText("офлайн-вариантов", substring=true).assertDoesNotExist()
        val auto = compose.onNodeWithText("Автопоиск пульта").fetchSemanticsNode().boundsInRoot
        val manual = compose.onNodeWithText("Проверять по одному").fetchSemanticsNode().boundsInRoot
        assertTrue(manual.top > auto.bottom)
        capture("pool-pairing-unknown.png")
        compose.onNodeWithText("Все устройства",substring=false).performClick()
        compose.onNodeWithText("Телевизор",substring=false).performClick()
        compose.onNodeWithTag("ir-search").performTextInput("dex")
        compose.onNodeWithText("DEXP",substring=false).assertIsDisplayed().performClick()
        compose.onNodeWithTag("ir-search").assertTextContains("DEXP")
        compose.onNodeWithText("Автопоиск пульта").performScrollTo().assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("Точных кодов марки нет",substring=true).assertDoesNotExist()
        capture("pool-pairing-dexp.png")
    }

    @Test fun numberMediaEntryIsVisibleWithoutScrollingTVRemote() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext<Application>())
        compose.setContent { MaterialTheme(colorScheme=darkColorScheme()) { RemoteScreen(vm) } }
        compose.onNodeWithText("Цифры и медиакнопки").assertIsDisplayed()
        capture("pool-remote-fixed.png")
        compose.onNodeWithText("Цифры и медиакнопки").performClick()
        compose.onNodeWithText("Клавиатура пульта").assertIsDisplayed()
        compose.onNodeWithText("1",substring=false).assertIsDisplayed()
        compose.onNodeWithText("0",substring=false).assertIsDisplayed()
        compose.onNodeWithText("▶/Ⅱ",substring=false).assertIsDisplayed()
        capture("pool-keypad-fixed.png")
    }
}

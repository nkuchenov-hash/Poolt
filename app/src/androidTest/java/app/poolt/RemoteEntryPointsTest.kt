package app.poolt

import android.app.Application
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteEntryPointsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun noBrandAndUnknownDexpShowAutoSearchBeforeModelInput() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext<Application>())
        val profile = IrProfile("test","LG","Example",DeviceType.TV,38000,
            IrProtocolType.NEC,1,-1,mapOf(RemoteCommand.POWER to 1))
        compose.setContent {
            MaterialTheme(colorScheme=darkColorScheme()) {
                DevicePickerContent(MainUiState(irAvailable=true,irProfiles=listOf(profile)),vm)
            }
        }
        compose.onNodeWithText("Автопоиск пульта").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("Модель (необязательно)").assertDoesNotExist()
        compose.onNodeWithText("ТВ",substring=false).performClick()
        compose.onNodeWithText("Уточнить марку или модель (необязательно)").performScrollTo().performClick()
        compose.onNodeWithText("DEXP",substring=false).performScrollTo().performClick()
        compose.onNodeWithText("Автопоиск пульта").performScrollTo().assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("Точных кодов марки нет",substring=true).performScrollTo().assertExists()
    }

    @Test fun numberMediaEntryIsVisibleWithoutScrollingTVRemote() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext<Application>())
        compose.setContent { MaterialTheme(colorScheme=darkColorScheme()) { RemoteScreen(vm) } }
        compose.onNodeWithText("Цифры и медиакнопки").assertIsDisplayed().performClick()
        compose.onNodeWithText("Клавиатура пульта").assertIsDisplayed()
        compose.onNodeWithText("1",substring=false).assertExists()
        compose.onNodeWithText("▶/Ⅱ",substring=false).assertExists()
    }
}

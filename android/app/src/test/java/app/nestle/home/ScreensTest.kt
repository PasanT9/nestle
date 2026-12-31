package app.nestle.home

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.nestle.home.data.Vacuum
import app.nestle.home.data.VacuumAction
import app.nestle.home.data.VacuumRoom
import app.nestle.home.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The screens as drawn on a landscape tablet. Every button only records that it was pressed. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp-land")
class ScreensTest {
    @get:Rule val screen = createComposeRule()

    private val pressed = mutableListOf<String>()
    private val robot = Vacuum(
        configured = true, reachable = true, state = "docked", battery = 80,
        rooms = listOf(VacuumRoom(3, "Living room"), VacuumRoom(7, "Kitchen")),
    )

    private fun vacuumScreen(state: UiState) = screen.setContent {
        NestleTheme(false) {
            VacuumScreen(
                state, DayPart.Morning, true,
                onAction = { pressed += it.name },
                onToggleRoom = { pressed += "room $it" },
                onDismissMessage = {},
                onBack = { pressed += "back" },
            )
        }
    }

    private fun utilities(state: UiState) = screen.setContent {
        NestleTheme(false) {
            DashboardScreen(
                state, DayPart.Morning, true,
                onToggle = { pressed += "plug $it" },
                onSetAll = { pressed += "all $it" },
                onRefresh = { pressed += "refresh" },
                onSettings = { pressed += "settings" },
                onDismissMessage = {},
                onAddPlug = { pressed += "add" },
                onVacuum = { pressed += "vacuum" },
                onBack = { pressed += "back" },
            )
        }
    }

    private fun button(action: VacuumAction) = screen.onNode(hasText(action.name) and hasClickAction())

    private fun room(name: String) = screen.onNode(hasText(name, substring = true) and isToggleable())

    private fun shows(text: String) = screen.onNodeWithText(text, substring = true).assertIsDisplayed()

    private fun doesNotShow(text: String) = screen.onNodeWithText(text, substring = true).assertDoesNotExist()

    @Test fun aDockedVacuumOffersStartAndRooms() {
        vacuumScreen(UiState(vacuum = robot, vacuumChecked = true))
        shows("Whole home. Tap rooms")
        button(VacuumAction.Pause).assertIsNotEnabled()
        button(VacuumAction.Dock).assertIsNotEnabled()
        room("Kitchen").assertIsEnabled().performClick()
        button(VacuumAction.Start).assertIsEnabled().performClick()
        screen.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("room 7", "Start", "back"), pressed)
    }

    @Test fun chosenRoomsAreTickedAndNumberedInPickOrder() {
        vacuumScreen(UiState(vacuum = robot, vacuumRooms = listOf(7, 3), vacuumChecked = true))
        shows("2 rooms, in the order picked")
        room("1. Kitchen").assertIsOn()
        room("2. Living room").assertIsOn()
    }

    @Test fun whileCleaningRoomsAreLockedAndNotCalledTheWholeHome() {
        vacuumScreen(UiState(vacuum = robot.copy(state = "cleaning"), vacuumChecked = true))
        doesNotShow("Whole home")
        shows("Rooms can be picked after this clean.")
        room("Kitchen").assertIsNotEnabled()
        button(VacuumAction.Start).assertIsNotEnabled()
        button(VacuumAction.Pause).assertIsEnabled()
        button(VacuumAction.Dock).assertIsEnabled()
    }

    @Test fun whilePausedStartResumes() {
        vacuumScreen(UiState(vacuum = robot.copy(state = "paused"), vacuumChecked = true))
        doesNotShow("Whole home")
        shows("Start resumes this clean.")
        room("Kitchen").assertIsNotEnabled()
        button(VacuumAction.Start).assertIsEnabled()
    }

    @Test fun anUnreachableVacuumCannotBeCommanded() {
        vacuumScreen(UiState(vacuum = robot.copy(reachable = false, error = "No answer."), vacuumChecked = true))
        shows("Not reachable")
        VacuumAction.entries.forEach { button(it).assertIsNotEnabled() }
        room("Kitchen").assertIsNotEnabled()
    }

    @Test fun beforeTheFirstReadItDoesNotClaimThereIsNoVacuum() {
        vacuumScreen(UiState())
        shows("Checking the vacuum")
        doesNotShow("No vacuum is set up")
    }

    @Test fun aBackendWithoutAVacuumIsExplained() {
        vacuumScreen(UiState(vacuumChecked = true))
        shows("No vacuum is set up on the backend.")
    }

    private fun plug(id: String, name: String, isNew: Boolean = false, online: Boolean = true) =
        PlugUi(id, name, name, "", app.nestle.home.data.PlugIcon.entries.first(), online, false, null, false, isNew)

    @Test fun utilitiesShowsNewPlugsAndTheVacuumWithAddAsASmallButton() {
        utilities(UiState(plugs = listOf(plug("a", "Fan"), plug("b", "Brand new", isNew = true)), vacuum = robot))
        screen.onNodeWithText("Brand new").assertIsDisplayed()
        doesNotShow("Add plug")
        screen.onNodeWithContentDescription("Add plug").performClick()
        screen.onNodeWithText("Vacuum").performClick()
        // Plug cards ignore taps for a moment, so a double tap on the way in switches nothing.
        screen.mainClock.advanceTimeBy(500)
        screen.onNodeWithText("Fan").performClick()
        assertEquals(listOf("add", "vacuum", "plug a"), pressed)
    }
}

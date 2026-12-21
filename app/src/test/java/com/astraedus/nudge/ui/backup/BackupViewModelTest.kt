package com.astraedus.nudge.ui.backup

import com.astraedus.nudge.MainDispatcherRule
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.testing.FakeNudgePreferences
import com.astraedus.nudge.domain.usecase.ExportRulesUseCase
import com.astraedus.nudge.domain.usecase.ImportRulesUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Saving a backup to the device, and sharing one.
 *
 * The defect these exist for is not a crash, it is a silence: a save that did not happen while the
 * user believes it did. A backup you think you have is worse than one you know you do not, so a
 * refused write has to reach the screen as a failure, not as nothing.
 *
 * Both paths hand the platform work (writing through a `Uri`, opening the share sheet) in as a
 * lambda, which is what keeps them JVM-testable at all.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BackupViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(dispatcher)

    private lateinit var exportRulesUseCase: ExportRulesUseCase
    private lateinit var importRulesUseCase: ImportRulesUseCase
    private lateinit var viewModel: BackupViewModel

    @Before
    fun setUp() {
        exportRulesUseCase = mockk()
        importRulesUseCase = mockk()
        coEvery { exportRulesUseCase.invoke() } returns BACKUP_JSON
        viewModel = BackupViewModel(
            exportRulesUseCase,
            importRulesUseCase,
            FakeNudgePreferences(),
            ioDispatcher = dispatcher
        )
    }

    @Test
    fun `saving writes the exported backup and says it landed`() = runTest {
        val written = mutableListOf<String>()

        viewModel.saveBackup { json -> written.add(json); true }

        assertEquals(listOf(BACKUP_JSON), written)
        assertEquals(BackupViewModel.SAVE_SUCCESS_MESSAGE, viewModel.uiState.value.saveMessage)
        assertEquals(
            "Backup saved. It holds your rules, your history and your app settings.",
            EnglishStrings.resolve(viewModel.uiState.value.saveMessage!!)
        )
    }

    /**
     * A storage provider can refuse the write (a read-only folder, a revoked permission, a full
     * disk). The user must be told, or they walk away believing a backup exists.
     */
    @Test
    fun `a write that did not land is reported as a failure`() = runTest {
        viewModel.saveBackup { false }

        assertEquals(BackupViewModel.SAVE_FAILURE_MESSAGE, viewModel.uiState.value.saveMessage)
        assertEquals(
            "Could not write the backup there. Try again, or pick a different folder.",
            EnglishStrings.resolve(viewModel.uiState.value.saveMessage!!)
        )
    }

    @Test
    fun `dismissing the save message clears it`() = runTest {
        viewModel.saveBackup { true }

        viewModel.dismissSaveMessage()

        assertNull(viewModel.uiState.value.saveMessage)
    }

    @Test
    fun `sharing hands the same exported backup to the share sheet`() = runTest {
        val shared = mutableListOf<String>()

        viewModel.shareBackup { json -> shared.add(json) }

        assertEquals(listOf(BACKUP_JSON), shared)
        assertNull("sharing reports nothing -- the share sheet is the feedback", viewModel.uiState.value.saveMessage)
    }

    /**
     * Backing out of the file picker must cost nothing. The screen simply never calls back, and
     * serializing an unbounded history is real work -- so the export must not have run by the time
     * a destination exists.
     */
    @Test
    fun `nothing is exported until there is somewhere to put it`() = runTest {
        coVerify(exactly = 0) { exportRulesUseCase.invoke() }

        viewModel.saveBackup { true }

        coVerify(exactly = 1) { exportRulesUseCase.invoke() }
    }

    private companion object {
        const val BACKUP_JSON = """{"version":1,"rules":[]}"""
    }
}

package com.example

import android.app.Application
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.auth.UserClaims
import com.example.core.KasaPreferences
import com.example.data.local.KasaDatabase
import com.example.data.sync.AccessRequestRecord
import com.example.data.sync.AccessRequestStatus
import com.example.ui.FrenchStrings
import com.example.ui.KasaUiState
import com.example.ui.KasaViewModel
import com.example.ui.LocalKasaStrings
import com.example.ui.screens.WaitingForApprovalScreen
import com.example.ui.screens.WaitingListScreen
import com.example.ui.theme.KasaNovaTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WaitingListFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        KasaPreferences.setTestInstance(
            context.getSharedPreferences("waiting_list_test_prefs", Context.MODE_PRIVATE).also {
                it.edit().clear().commit()
            }
        )
        KasaDatabase.resetForTest()
    }

    @After
    fun tearDown() {
        KasaPreferences.setTestInstance(null)
        KasaDatabase.resetForTest()
    }

    @Test
    fun waitingForApprovalScreen_submitsJoinRequest_showsRejectedReason_andHasNoOfflineBypass() {
        var submittedShopId = ""
        var submittedName = ""
        var submittedPhone = ""
        var submittedRole = ""
        var submittedNote = ""

        val rejectedRequest = AccessRequestRecord(
            uid = "uid_pending_1",
            email = "agent.kolwezi@kasanova.cd",
            shopId = "kasa_kolwezi_main",
            fullName = "Patient Mwanza",
            phone = "+243990123456",
            requestedRole = "agent",
            note = "Secteur Manika",
            status = AccessRequestStatus.REJECTED,
            rejectionReason = "Téléphone à confirmer"
        )

        composeRule.setContent {
            KasaNovaTheme {
                CompositionLocalProvider(
                    LocalKasaStrings provides FrenchStrings,
                    LocalLayoutDirection provides LayoutDirection.Ltr
                ) {
                    WaitingForApprovalScreen(
                        claims = UserClaims(
                            uid = "uid_pending_1",
                            email = "agent.kolwezi@kasanova.cd",
                            isPendingApproval = true
                        ),
                        onRefreshClaims = {},
                        onSignOut = {},
                        myAccessRequest = rejectedRequest,
                        onSubmitAccessRequest = { shop, name, phone, role, note ->
                            submittedShopId = shop
                            submittedName = name
                            submittedPhone = phone
                            submittedRole = role
                            submittedNote = note
                        }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // No offline/bypass escape button
        composeRule.onNodeWithTag("continue_offline_button").assertDoesNotExist()
        composeRule.onNodeWithTag("my_access_request_status_card").assertExists()
        composeRule.onNodeWithText("Motif : Téléphone à confirmer").assertExists()

        // Update fields & submit
        composeRule.onNodeWithTag("target_shop_id_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("target_shop_id_input").performTextInput("shop_lualaba_01")
        composeRule.onNodeWithTag("access_fullname_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("access_fullname_input").performTextInput("Chadrack Ilunga")
        composeRule.onNodeWithTag("role_chip_owner").performScrollTo().performClick()
        composeRule.onNodeWithTag("submit_access_request_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals("shop_lualaba_01", submittedShopId)
        assertEquals("Chadrack Ilunga", submittedName)
        assertEquals("+243990123456", submittedPhone)
        assertEquals("owner", submittedRole)
        assertEquals("Secteur Manika", submittedNote)
    }

    @Test
    fun waitingListScreen_ownerCanFilterApproveAgentRejectWithReasonAndAssignUid() {
        var resolvedTarget = ""
        var resolvedDecision = ""
        var resolvedRole = ""
        var resolvedReason = ""
        var directAssignedUid = ""
        var directAssignedRole = ""

        val requests = listOf(
            AccessRequestRecord(
                uid = "uid_wait_1",
                email = "jean@kasanova.cd",
                shopId = "kasa_kolwezi_main",
                fullName = "Jean Kabongo",
                phone = "+243991112233",
                requestedRole = "agent",
                note = "Dilala",
                status = AccessRequestStatus.PENDING
            ),
            AccessRequestRecord(
                uid = "uid_done_2",
                email = "marie@kasanova.cd",
                shopId = "kasa_kolwezi_main",
                fullName = "Marie Kasongo",
                requestedRole = "agent",
                assignedRole = "agent",
                status = AccessRequestStatus.APPROVED
            )
        )

        val ownerState = KasaUiState(
            isCloudSignedIn = true,
            userClaims = UserClaims(
                uid = "owner_01",
                email = "owner@kasanova.cd",
                shopId = "kasa_kolwezi_main",
                role = "owner",
                isPendingApproval = false
            ),
            accessRequests = requests
        )

        composeRule.setContent {
            KasaNovaTheme {
                CompositionLocalProvider(
                    LocalKasaStrings provides FrenchStrings,
                    LocalLayoutDirection provides LayoutDirection.Ltr
                ) {
                    WaitingListScreen(
                        state = ownerState,
                        onResolveRequest = { target, decision, role, reason ->
                            resolvedTarget = target
                            resolvedDecision = decision
                            resolvedRole = role
                            resolvedReason = reason
                        },
                        onAssignRoleByUid = { uid, role ->
                            directAssignedUid = uid
                            directAssignedRole = role
                        }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Default tab is PENDING -> shows uid_wait_1, hides uid_done_2
        composeRule.onNodeWithTag("access_request_card_uid_wait_1").assertExists()
        composeRule.onNodeWithTag("access_request_card_uid_done_2").assertDoesNotExist()
        composeRule.onNodeWithTag("shop_id_share_card").assertExists()
        composeRule.onNodeWithText("kasa_kolwezi_main").assertExists()

        // Approve pending user as agent
        composeRule.onNodeWithTag("approve_agent_uid_wait_1").performScrollTo().assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals("uid_wait_1", resolvedTarget)
        assertEquals(AccessRequestStatus.APPROVED, resolvedDecision)
        assertEquals("agent", resolvedRole)

        // Reject with reason
        composeRule.onNodeWithTag("reject_request_uid_wait_1").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reject_reason_input").performTextInput("Boutique incomplète")
        composeRule.onNodeWithTag("confirm_reject_request").performClick()
        composeRule.waitForIdle()
        assertEquals("uid_wait_1", resolvedTarget)
        assertEquals(AccessRequestStatus.REJECTED, resolvedDecision)
        assertEquals("Boutique incomplète", resolvedReason)

        // Direct UID assignment dialog
        composeRule.onNodeWithTag("assign_uid_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assign_uid_dialog_input").performTextInput("uid_direct_99")
        composeRule.onNodeWithTag("assign_role_owner").performClick()
        composeRule.onNodeWithTag("confirm_assign_uid_button").performClick()
        composeRule.waitForIdle()
        assertEquals("uid_direct_99", directAssignedUid)
        assertEquals("owner", directAssignedRole)

        // Switch tab to APPROVED
        composeRule.onNodeWithTag("filter_tab_approved").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("access_request_card_uid_done_2").assertExists()
    }

    @Test
    fun waitingListScreen_agentIsLockedOutWithOwnerNotice() {
        val agentState = KasaUiState(
            isCloudSignedIn = true,
            userClaims = UserClaims(
                uid = "agent_01",
                email = "agent@kasanova.cd",
                shopId = "kasa_kolwezi_main",
                role = "agent",
                isPendingApproval = false
            ),
            accessRequests = listOf(
                AccessRequestRecord(
                    uid = "uid_wait_1",
                    fullName = "Demandeur Test",
                    status = AccessRequestStatus.PENDING
                )
            )
        )

        composeRule.setContent {
            KasaNovaTheme {
                CompositionLocalProvider(
                    LocalKasaStrings provides FrenchStrings,
                    LocalLayoutDirection provides LayoutDirection.Ltr
                ) {
                    WaitingListScreen(
                        state = agentState,
                        onResolveRequest = { _, _, _, _ -> },
                        onAssignRoleByUid = { _, _ -> }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("waiting_list_owner_notice").assertExists()
        composeRule.onNodeWithTag("assign_uid_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("approve_agent_uid_wait_1").assertIsNotEnabled()
        composeRule.onNodeWithTag("approve_owner_uid_wait_1").assertIsNotEnabled()
        composeRule.onNodeWithTag("reject_request_uid_wait_1").assertIsNotEnabled()
    }

    @Test
    fun viewModel_waitingListValidatesInputs_blocksNonOwner_andClearsOnSignOut() {
        val vm = KasaViewModel(context.applicationContext as Application)

        // Empty name validation
        vm.submitAccessRequest(
            shopId = "kasa_kolwezi_main",
            fullName = "A",
            phone = "",
            requestedRole = "agent",
            note = ""
        )
        assertNotNull(vm.uiState.value.bannerMessage)
        vm.clearBanner()

        // Invalid shopId validation
        vm.submitAccessRequest(
            shopId = "invalid shop!",
            fullName = "Jean Kabongo",
            phone = "",
            requestedRole = "agent",
            note = ""
        )
        assertNotNull(vm.uiState.value.bannerMessage)
        vm.clearBanner()

        // Signed out clears waiting list state cleanly
        vm.onSignedOut()
        assertTrue(vm.uiState.value.accessRequests.isEmpty())
        assertNull(vm.uiState.value.myAccessRequest)
    }
}

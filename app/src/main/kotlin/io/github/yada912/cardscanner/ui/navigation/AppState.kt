package io.github.yada912.cardscanner.ui.navigation

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.WriteDryRunReport
import io.github.yada912.cardscanner.model.WriteRequest

sealed interface SubRoute {
    data object FullVault : SubRoute
    data class CardDetail(val cardId: String) : SubRoute
    data object MifareKeys : SubRoute
    data object TransferHub : SubRoute
    data object JsonConfigEditor : SubRoute
    data object RawTagSession : SubRoute
}

@Stable
class AppNavigator(
    initialTab: String = "scan",
) {
    var selectedTab by mutableStateOf(initialTab)
    var subRoute by mutableStateOf<SubRoute?>(null)
    var preselectedCloneCardId by mutableStateOf<String?>(null)
    var preselectedEmulateCardId by mutableStateOf<String?>(null)
    var snackbarMessage by mutableStateOf<String?>(null)
    var snackbarIsError by mutableStateOf(false)

    fun selectTab(tabId: String) {
        selectedTab = tabId
        subRoute = null
    }

    fun openSubRoute(route: SubRoute) {
        subRoute = route
    }

    fun popSubRoute(): Boolean {
        if (subRoute != null) {
            subRoute = null
            return true
        }
        return false
    }

    fun navigateToClone(cardId: String) {
        preselectedCloneCardId = cardId
        selectedTab = "write"
        subRoute = null
    }

    fun navigateToEmulate(cardId: String) {
        preselectedEmulateCardId = cardId
        selectedTab = "emulate"
        subRoute = null
    }

    fun showMessage(message: String, isError: Boolean = false) {
        snackbarMessage = message
        snackbarIsError = isError
    }

    fun clearMessage() {
        snackbarMessage = null
    }
}

data class PlatformBridge(
    val startActivityIntent: (Intent) -> Unit,
    val copyToClipboard: (label: String, text: String) -> Unit,
    val createDocument: (suggestedName: String, mimeType: String, onUri: (Uri) -> Unit) -> Unit,
    val openDocument: (onUri: (Uri) -> Unit) -> Unit,
    val armDryRunCheck: (request: WriteRequest, onResult: (SystemResult<WriteDryRunReport>) -> Unit) -> Unit,
    val cancelDryRunCheck: () -> Unit,
    val exportDirectoryPath: () -> String,
)

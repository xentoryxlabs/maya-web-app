import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.xentoryxlabs.mayacompanion.CompanionApp

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport { CompanionApp(web = true) }
}

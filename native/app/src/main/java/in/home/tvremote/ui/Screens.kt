package `in`.home.tvremote.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import `in`.home.tvremote.Panel
import `in`.home.tvremote.TvChoice
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import `in`.home.tvremote.R
import `in`.home.tvremote.RemoteController
import `in`.home.tvremote.RemoteState

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(18.dp), content = content)
}

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineLarge)

@Composable
private fun Words(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)

/** The one thing to do on a page. */
@Composable
private fun MainButton(text: String, onClick: () -> Unit, @DrawableRes icon: Int? = null, colour: Color = MaterialTheme.colorScheme.primary, ink: Color = MaterialTheme.colorScheme.onPrimary) =
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 68.dp), shape = MaterialTheme.shapes.medium, colors = ButtonDefaults.buttonColors(colour, ink)) { KeyLabel(text, icon) }

@Composable
private fun OtherButton(text: String, onClick: () -> Unit) =
    MainButton(text, onClick, colour = MaterialTheme.colorScheme.secondaryContainer, ink = MaterialTheme.colorScheme.onSecondaryContainer)

@Composable
private fun QuietButton(text: String, onClick: () -> Unit) = TextButton(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun TypeScreen(state: RemoteState, remote: RemoteController, speak: () -> Unit) = Page {
    val focus = remember { FocusRequester() }
    var field by remember { mutableStateOf(TextFieldValue(state.typed, TextRange(state.typed.length))) }
    LaunchedEffect(state.typed) { if (field.text != state.typed) field = TextFieldValue(state.typed, TextRange(state.typed.length)) }
    LaunchedEffect(Unit) { focus.requestFocus() } // opens the phone's keyboard
    Title(stringResource(R.string.search_youtube))
    OutlinedTextField(
        field, { field = it; remote.typed(it.text) }, Modifier.fillMaxWidth().focusRequester(focus).testTag("text"),
        textStyle = MaterialTheme.typography.titleLarge, singleLine = true, shape = MaterialTheme.shapes.medium,
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { remote.search() }),
    )
    MainButton(stringResource(R.string.search), remote::search)
    Words(stringResource(state.speechHint))
    MainButton(stringResource(R.string.speak), speak, R.drawable.ic_mic, YouTubeRed, Color.White)
    QuietButton(stringResource(R.string.back_to_remote), remote::closeTyping)
}

@Composable
fun ListenScreen(done: () -> Unit) = Page {
    Icon(painterResource(R.drawable.ic_mic), null, Modifier.size(96.dp), MaterialTheme.colorScheme.primary)
    Title(stringResource(R.string.speak_now))
    Words(stringResource(R.string.tv_listening))
    OtherButton(stringResource(R.string.done), done)
}

/** The one thing besides the remote: choosing and adding TVs, in a panel over it. */
@Composable
fun TvPanel(panel: Panel, state: RemoteState, remote: RemoteController) = Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f)).pointerInput(Unit) { detectTapGestures { remote.closePanel() } }.testTag("outside"))
    Surface(
        Modifier.align(Alignment.BottomCenter).widthIn(max = 520.dp).fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }, // touches here don't close it
        RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), MaterialTheme.colorScheme.inverseSurface, MaterialTheme.colorScheme.inverseOnSurface,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(22.dp), Arrangement.spacedBy(14.dp)) {
            when (panel) {
                Panel.Tvs -> TvList(state, remote)
                is Panel.Adding -> Adding(panel, remote)
                is Panel.Details -> state.tvs.find { it.key == panel.tv }?.let { key(it.key) { Details(it, panel.new, remote) } }
            }
        }
    }
}

@Composable
private fun PanelTitle(text: String) = Text(text, style = MaterialTheme.typography.titleLarge)

@Composable
private fun PanelWords(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun ColumnScope.TvList(state: RemoteState, remote: RemoteController) {
    PanelTitle(stringResource(R.string.your_tvs))
    for (tv in state.tvs) {
        val now = tv.key == state.tv
        val edit = stringResource(R.string.edit_tv, tv.shownName())
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Surface(
                { remote.useTv(tv.key) }, Modifier.weight(1f).heightIn(min = 64.dp).testTag("tv ${tv.key}"), shape = MaterialTheme.shapes.medium, color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface, border = if (now) BorderStroke(3.dp, MaterialTheme.colorScheme.inverseOnSurface) else BorderStroke(2.dp, PanelLine),
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text(tv.shownName(), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (now && state.works) Text(stringResource(R.string.on_now), style = MaterialTheme.typography.bodySmall)
                }
            }
            IconButton({ remote.editTv(tv.key) }, Modifier.size(52.dp).semantics { contentDescription = edit }) { KeyIcon(R.drawable.ic_edit, 26.dp) }
        }
    }
    MainButton(stringResource(R.string.add_tv), remote::addTv)
}

@Composable
private fun ColumnScope.Adding(panel: Panel.Adding, remote: RemoteController) {
    PanelTitle(stringResource(if (panel.asksCode) R.string.type_code else if (panel.text == R.string.forgotten) R.string.connect_again else R.string.add_your_tv))
    PanelWords(stringResource(panel.text))
    when {
        panel.asksCode -> CodeEntry(remote)
        panel.stopped -> MainButton(stringResource(R.string.try_again), remote::addTv)
        panel.choices.isNotEmpty() -> for (tv in panel.choices) MainButton(tv.name.ifEmpty { tv.address }, { remote.pair(tv.address) })
        else -> Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(34.dp), MaterialTheme.colorScheme.tertiary, 4.dp)
            Text(stringResource(R.string.looking), style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Its name, and the address that wakes it unless it gives that out itself. */
@Composable
private fun ColumnScope.Details(tv: TvChoice, new: Boolean, remote: RemoteController) {
    var name by rememberSaveable { mutableStateOf(tv.name) }
    var nameTouched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(tv.name) { if (!nameTouched) name = tv.name } // the TV may say its name a moment after pairing
    var address by rememberSaveable { mutableStateOf(tv.wakes.orEmpty()) }
    val asks = if (new) tv.shares == false else tv.shares != true
    val done = { remote.saveTv(tv.key, name, address.takeIf { asks }) }
    PanelTitle(if (new) stringResource(R.string.connected) else tv.shownName())
    OutlinedTextField(
        name, { name = it.take(24); nameTouched = true }, Modifier.fillMaxWidth().testTag("name"), singleLine = true, shape = MaterialTheme.shapes.medium, colors = onPanel(),
        label = { Text(stringResource(R.string.tv_name)) }, textStyle = MaterialTheme.typography.titleMedium,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = if (asks) ImeAction.Next else ImeAction.Done), keyboardActions = KeyboardActions(onDone = { done() }),
    )
    if (asks) {
        OutlinedTextField(
            address, { address = it.uppercase().take(20) }, Modifier.fillMaxWidth().testTag("mac"), singleLine = true, shape = MaterialTheme.shapes.medium, colors = onPanel(),
            label = { Text(stringResource(R.string.mac_address)) }, textStyle = MaterialTheme.typography.titleMedium,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { done() }),
        )
        PanelWords(stringResource(R.string.mac_hint))
    }
    MainButton(stringResource(R.string.done), done)
}

@Composable
private fun ColumnScope.CodeEntry(remote: RemoteController) {
    var code by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        code, { code = it.uppercase().filter(Char::isLetterOrDigit).take(6) }, Modifier.fillMaxWidth().focusRequester(focus).testTag("code"),
        singleLine = true, shape = MaterialTheme.shapes.medium, colors = onPanel(),
        textStyle = MaterialTheme.typography.headlineLarge.merge(TextStyle(letterSpacing = .25.em, textAlign = TextAlign.Center)),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { remote.enterCode(code) }),
    )
    MainButton(stringResource(R.string.done), { remote.enterCode(code) })
}

private val PanelLine = Color(0xFFB4C3C9)

@Composable
private fun onPanel() = MaterialTheme.colorScheme.inverseOnSurface.let { ink ->
    OutlinedTextFieldDefaults.colors(focusedTextColor = ink, unfocusedTextColor = ink, focusedBorderColor = ink, unfocusedBorderColor = ink.copy(alpha = .6f), focusedLabelColor = ink, unfocusedLabelColor = ink, cursorColor = ink)
}

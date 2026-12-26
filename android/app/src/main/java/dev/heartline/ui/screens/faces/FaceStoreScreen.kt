package dev.heartline.ui.screens.faces

import dev.heartline.ui.components.charts.of
import dev.heartline.ui.components.faces.FaceArt
import dev.heartline.ui.components.faces.FacePreview
import dev.heartline.ui.components.faces.rememberFaceValues
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Gutter
import dev.heartline.ui.screens.NavGroup
import dev.heartline.ui.screens.ScrollPage
import dev.heartline.ui.screens.watch.ZeppSignIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.app.LinkState
import dev.heartline.service.faces.FaceStore
import dev.heartline.service.faces.FaceStyle
import dev.heartline.service.faces.GlassFaces
import dev.heartline.service.faces.OtherFace
import dev.heartline.service.faces.StoreFace
import dev.heartline.service.faces.StoreShelf
import dev.heartline.ui.Icons
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.HL
import java.util.Locale
import kotlinx.coroutines.delay

/** Zepp's watch faces for this watch: shelves along the top, a search over all of them, and three across. */
@Composable
fun FaceStoreScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val store by controller.faceStore.collectAsStateWithLifecycle()
    val others by controller.otherWatchFaces.collectAsStateWithLifecycle()
    val worn by controller.currentWatchFace.collectAsStateWithLifecycle()
    var shelf by rememberSaveable { mutableStateOf(FaceStore.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim()
    var mine by rememberSaveable { mutableStateOf(false) }
    var sold by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val key = if (q.isEmpty()) shelf else "search/$q"
    LaunchedEffect(mine, shelf, q, store.signedIn) {
        when {
            // A face bought or marked in Zepp a moment ago has to be there, so Mine always asks.
            mine -> PINNED.forEach { controller.openFaceShelf(it, again = true) }
            q.isEmpty() -> if (shelf != OURS.key) controller.openFaceShelf(shelf)
            else -> { delay(450); controller.searchFaces(q) }
        }
    }
    // In order of the model's guesses, a category is whole at once: the guesses know every face in the store and where it belongs.
    var matched by rememberSaveable { mutableStateOf(false) }
    val matching = matched && store.guesses.isNotEmpty()
    val whole = matching && q.isEmpty() && (shelf == FaceStore.EVERY || shelf.startsWith("category/"))
    val shelfTitle = store.shelves.firstOrNull { it.key == shelf }?.title
    val faces = remember(store, key, sold, matching, whole) {
        val all = if (whole) store.guesses.filter { shelf == FaceStore.EVERY || shelfTitle in it.shelves }.map { it.face }
            else store.faces[key]?.let { l -> if (matching) l.sortedByDescending { f -> store.guess(f.id)?.stars ?: -1f } else l }
        all?.filter { sold == null || sold == !it.free }
    }
    // Pinned is what the Zepp account has: what it got from the store and what it marked there. Favourites are the hearts given here.
    // Scored has the stars given here, the best first.
    var part by rememberSaveable { mutableStateOf("pinned") }
    var scoring by remember { mutableStateOf<StoreFace?>(null) }
    var soldHearts by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val pinned = remember(store.faces) { PINNED.mapNotNull { store.faces[it] }.takeIf { it.isNotEmpty() }?.flatten()?.distinctBy { it.id } }
    val favourites = remember(store.faces, store.liked) { store.liked.map { store.face(it.id) ?: it } }
    val stars = remember(store.scored) { store.scored.associate { it.face.id to it.stars } }
    val scored = remember(store.faces, store.scored) { store.scored.sortedByDescending { it.stars }.map { store.face(it.face.id) ?: it.face } }
    // The model's best among the faces with no score yet, so scoring one moves it from here to Scored.
    val foryou = remember(store.guesses, stars, soldHearts) { store.guesses.asSequence().filter { it.face.id !in stars && (soldHearts == null || soldHearts == !it.face.free) }.take(100).map { it.face }.toList() }
    val likedIds = remember(store.liked) { store.liked.map { it.id }.toSet() }
    val on = remember(others) { others.map { it.id }.toSet() }
    // Heartline's own stand on a shelf of theirs: one that isn't on the watch is found here.
    val context = LocalContext.current
    val look by controller.weaveLook.collectAsStateWithLifecycle()
    val ours = remember(look) { FaceStyle.offered(look).filter { it != FaceStyle.GLASS || GlassFaces.available(context) } }
    val designs by controller.faceDesigns.collectAsStateWithLifecycle()
    val sentFaces by controller.sentFaceDesigns.collectAsStateWithLifecycle()
    val glass = sentFaces[FaceStyle.GLASS] != null
    val onWatch by controller.watchFaces.collectAsStateWithLifecycle()
    val ids = onWatch.ids
    val grid = rememberLazyGridState()
    LaunchedEffect(mine, shelf, q, sold, part, soldHearts, matching) { grid.scrollToItem(0) }
    // More as the end comes near. Sold faces are thin on some shelves, so with a filter on it reads ahead further.
    val near by remember { derivedStateOf { grid.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 24 } } }
    if (!mine && !whole && key in store.more && key !in store.loading && store.error == null)
        LaunchedEffect(near, key, faces?.size, store.faces[key]?.size, sold) { if (near) controller.moreFaces(key, if (sold == null || key == FaceStore.EVERY) 1 else 4) }

    // The search and the shelves stay put: the longest shelf is some 65 rows.
    Column(Modifier.fillMaxSize()) {
    WatchHeader("Face store", onBack = { nav.pop() }) {
        if (!mine && store.guesses.isNotEmpty() && shelf != OURS.key) TextButton({ matched = !matched }, Modifier.semantics { selected = matched }) {
            Icon(if (matched) Icons.starred else Icons.star, null, Modifier.size(16.dp), tint = if (matched) c.warn else c.inkSoft); Spacer(Modifier.width(6.dp))
            Text("Best design", style = HL.type.label, color = if (matched) c.ink else c.inkSoft)
        }
    }
    if (store.signedIn != false) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalArrangement = Arrangement.SpaceBetween) {
            Segmented(listOf(false to "Browse", true to "Mine"), mine, { mine = it; query = "" })
            if (mine && part != "pinned") Segmented(listOf(null to "All", false to "Free", true to "Paid"), soldHearts, { soldHearts = it })
            else if (!mine) Segmented(listOf(null to "All", false to "Free", true to "Paid"), sold, { sold = it; if (it == true && (shelf == FaceStore.ALL || shelf == FaceStore.WEEK || shelf == OURS.key)) shelf = FaceStore.EVERY })
        }
        Gap(12)
    }
    if (store.signedIn != false && mine) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = Gutter)) {
            items(listOf("pinned" to "Pinned", "liked" to "Favourites", "scored" to "Scored", "foryou" to "For you").filter { it.first != "foryou" || store.guesses.isNotEmpty() }) { (k, name) -> ShelfChip(name, part == k) { part = k } }
        }
        Gap(8)
    }
    if (store.signedIn != false && !mine) {
        SearchField(query, store.total, { query = it }, Modifier.padding(horizontal = Gutter))
        Gap(12)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = Gutter)) {
            // Popular and This week have no sold faces.
            items(if (sold == true) store.shelves.filter { it.key != FaceStore.ALL && it.key != FaceStore.WEEK } else store.shelves.take(1) + OURS + store.shelves.drop(1), key = { it.key }) { s -> ShelfChip(s.title, q.isEmpty() && s.key == shelf) { query = ""; shelf = s.key } }
        }
        Gap(8)
    }
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxWidth().weight(1f), grid, contentPadding = PaddingValues(start = Gutter - 6.dp, end = Gutter - 6.dp, top = 6.dp, bottom = 40.dp)) {
        if (store.signedIn == false) item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(horizontal = 6.dp)) {
                Text("Sign in to Zepp to see its faces", style = HL.type.section, color = c.ink)
                Gap(6)
                MutedText("Zepp only shows its store to a signed-in account. It is the same sign-in GPS assist uses.")
                Gap(14)
                ZeppSignIn(controller)
                Gap(26)
                Text("Made in Heartline", style = HL.type.section, color = c.ink, modifier = Modifier.semantics { heading() })
                Gap(8)
            }
        }
        if (store.signedIn == false || !mine && q.isEmpty() && shelf == OURS.key) items(ours, key = { "ours ${it.key}" }) { st ->
            val there = st.id in ids && (st != FaceStyle.GLASS || glass)
            FaceCell(st.title, if (there && st.id == worn) "On your wrist" else if (there) "On the watch" else null, true, { nav.push(Route.WatchFaceEdit(st.key)) }) {
                FacePreview(designs.getValue(st), rememberFaceValues(controller), it.clip(CircleShape))
            }
        }
        else {
            if (store.error != null) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(horizontal = 6.dp)) {
                    Text(store.error!!, style = HL.type.small, color = c.pulse); Gap(10)
                    PillButton("Try again", { if (mine) PINNED.forEach { controller.openFaceShelf(it, again = true) } else controller.openFaceShelf(shelf, again = true) }, style = ButtonStyle.QUIET); Gap(14)
                }
            }
            if (mine) {
                val all = when (part) { "liked" -> favourites; "scored" -> scored; "foryou" -> foryou; else -> pinned }
                if (part == "foryou") item(span = { GridItemSpan(maxLineSpan) }) {
                    MutedText("The 100 faces Haiku finds best designed and most tasteful, out of those you haven't scored. Score one and it moves to Scored.", Modifier.padding(horizontal = 6.dp).padding(bottom = 12.dp))
                }
                val own = if (part == "pinned") all else all?.filter { soldHearts == null || soldHearts == !it.free }
                when {
                    own == null -> if (store.error == null) items(12) { Placeholder() }
                    own.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(when {
                            part == "pinned" -> "Faces you get from Zepp's store, or mark with a heart in Zepp, show here."
                            part == "liked" && favourites.isEmpty() -> "Tap the heart on any face in the store, free or paid, and it is kept here."
                            part == "scored" && scored.isEmpty() -> "Hold a face in the store, or open it, to give it 0 to 5 stars. Your scores show here, the best first."
                            else -> "None of these are ${if (soldHearts == true) "paid" else "free"}."
                        }, style = HL.type.small, color = c.inkSoft, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp))
                    }
                    else -> items(own, key = { "mine ${it.id}" }) { f -> FaceCell(f, worn, f.id in on, f.id in likedIds, stars[f.id], store.guess(f.id)?.stars, { controller.likeFace(f, it) }, { scoring = f }) { nav.push(Route.StoreFace(f.id)) } }
                }
            }
            else when {
                faces == null || faces.isEmpty() && !whole && (key in store.more || key in store.loading) -> if (store.error == null) items(12) { Placeholder() }
                faces.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                    MutedText(when { q.isNotEmpty() -> "No ${when (sold) { true -> "paid face"; false -> "free face"; null -> "face" }} in the store matches \"$q\"."; sold == true -> "No paid faces here."; else -> "Nothing here now." }, Modifier.padding(horizontal = 6.dp))
                }
                else -> items(faces, key = { it.id }) { f -> FaceCell(f, worn, f.id in on, f.id in likedIds, stars[f.id], store.guess(f.id)?.stars, { controller.likeFace(f, it) }, { scoring = f }) { nav.push(Route.StoreFace(f.id)) } }
            }
            if (!mine && !whole && !faces.isNullOrEmpty() && key in store.more) items(3) { Placeholder() }
        }
    }
    }
    scoring?.let { f ->
        AlertDialog(onDismissRequest = { scoring = null }, containerColor = c.surface,
            title = { Text(f.name, style = HL.type.section, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
            text = {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    FaceArt(f.picture, f.name, Modifier.size(150.dp)); Gap(16)
                    Stars(stars[f.id]) { controller.scoreFace(f, it); if (it != null) scoring = null }
                }
            }, confirmButton = {})
    }
}

/** Heartline's own faces, which don't come from Zepp. */
private val OURS = StoreShelf("heartline", "Heartline")

/** The shelves of the Zepp account's own faces, shown together as Pinned. */
private val PINNED = listOf(FaceStore.YOURS, FaceStore.LIKED)

@Composable
private fun FaceCell(f: StoreFace, worn: Long?, on: Boolean, liked: Boolean, stars: Int?, guess: Float?, like: (Boolean) -> Unit, score: () -> Unit, open: () -> Unit) =
    FaceCell(f.name, if (f.id == worn) "On your wrist" else if (on) "On the watch" else f.price, f.id == worn || on, open, score) {
        Box {
            FaceArt(f.picture, f.name, it)
            if (stars != null) Row(Modifier.align(Alignment.TopStart).offset(y = (-2).dp).semantics(mergeDescendants = true) { contentDescription = "$stars stars" }, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.starred, null, Modifier.size(13.dp), tint = HL.colors.warn); Text("$stars", style = HL.type.label, color = HL.colors.ink)
            }
            // The wearer's own score at the top, solid; the model's at the bottom, an outline.
            if (guess != null) Row(Modifier.align(Alignment.BottomStart).offset(y = 3.dp).semantics(mergeDescendants = true) { contentDescription = "The models give it ${tenth(guess)} stars" }, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.star, null, Modifier.size(12.dp), tint = HL.colors.inkSoft); Text(tenth(guess), style = HL.type.label, color = HL.colors.inkSoft)
            }
            // In the corner the round picture leaves free.
            Box(Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-8).dp).size(38.dp).clip(CircleShape)
                .clickable(role = Role.Checkbox, onClickLabel = if (liked) "Take ${f.name} out of favourites" else "Add ${f.name} to favourites") { like(!liked) }
                .semantics { selected = liked }, contentAlignment = Alignment.Center) { LikeIcon(liked, 17.dp) }
        }
    }

private fun tenth(stars: Float) = "%.1f".format(Locale.ROOT, stars)

/** 0 to 5 stars. A tap on the score it has takes it away; 0 is a score too, for a face that isn't liked at all. */
@Composable
private fun Stars(stars: Int?, give: (Int?) -> Unit) {
    val c = HL.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(CircleShape).clickable(role = Role.RadioButton, onClickLabel = "0 stars") { give(if (stars == 0) null else 0) }.semantics { selected = stars == 0 }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(if (stars == 0) c.warn else c.surface), contentAlignment = Alignment.Center) { Text("0", style = HL.type.label, color = if (stars == 0) c.paper else c.inkSoft) }
        }
        (1..5).forEach { n ->
            Box(Modifier.size(42.dp).clip(CircleShape).clickable(role = Role.RadioButton, onClickLabel = "$n stars") { give(if (stars == n) null else n) }.semantics { selected = stars == n }, contentAlignment = Alignment.Center) {
                val on = stars != null && n <= stars
                Icon(if (on) Icons.starred else Icons.star, "$n stars", Modifier.size(27.dp), tint = if (on) c.warn else c.inkSoft)
            }
        }
    }
}

@Composable
private fun LikeIcon(liked: Boolean, size: Dp) =
    Icon(if (liked) Icons.liked else Icons.like, if (liked) "In favourites" else "Not in favourites", Modifier.size(size), tint = if (liked) HL.colors.pulse else HL.colors.inkSoft)

@Composable
private fun FaceCell(name: String, under: String?, there: Boolean, open: () -> Unit, hold: (() -> Unit)? = null, picture: @Composable (Modifier) -> Unit) {
    val c = HL.colors
    Column(Modifier.clip(RoundedCornerShape(18.dp)).combinedClickable(role = Role.Button, onClickLabel = "Open $name", onLongClickLabel = hold?.let { "Score $name" }, onLongClick = hold, onClick = open).padding(6.dp).padding(bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        picture(Modifier.fillMaxWidth().aspectRatio(1f))
        Gap(8)
        Text(name, style = HL.type.label, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        if (under != null) Text(under, style = HL.type.label, color = if (there) c.pulse else c.inkSoft, maxLines = 1)
    }
}

@Composable
private fun Placeholder() {
    Column(Modifier.padding(6.dp).padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FaceArt(null, "", Modifier.fillMaxWidth().aspectRatio(1f))
        Gap(8)
        Box(Modifier.width(56.dp).height(10.dp).clip(RoundedCornerShape(5.dp)).background(HL.colors.line))
        Gap(6)
    }
}

@Composable
private fun SearchField(query: String, total: Int?, change: (String) -> Unit, modifier: Modifier) {
    val c = HL.colors
    val focus = LocalFocusManager.current
    Row(modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp)).background(c.surface).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.find, null, Modifier.size(18.dp), tint = c.inkSoft)
        Spacer(Modifier.width(12.dp))
        BasicTextField(query, change, Modifier.weight(1f), singleLine = true, textStyle = HL.type.body.copy(color = c.ink), cursorBrush = SolidColor(c.pulse),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            decorationBox = { field -> Box { if (query.isEmpty()) Text(total?.let { "Search %,d faces".format(it) } ?: "Search the store", style = HL.type.body, color = c.inkSoft, maxLines = 1); field() } })
        if (query.isNotEmpty()) TextButton({ change(""); focus.clearFocus() }) { Text("Clear", style = HL.type.label, color = c.inkSoft) }
    }
}

@Composable
private fun ShelfChip(title: String, on: Boolean, onClick: () -> Unit) {
    val c = HL.colors
    Box(Modifier.heightIn(min = 38.dp).clip(RoundedCornerShape(50)).background(if (on) c.ink else c.surface)
        .clickable(role = Role.Tab, onClick = onClick).semantics { selected = on }.padding(horizontal = 15.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
        Text(title, style = HL.type.label, color = if (on) c.paper else c.ink, maxLines = 1)
    }
}

/** A face that isn't one of Heartline's, by its number: from the store, on the watch, or both. */
@Composable
fun StoreFaceScreen(controller: HeartlineController, nav: Navigator, id: Long) {
    val c = HL.colors
    val store by controller.faceStore.collectAsStateWithLifecycle()
    val others by controller.otherWatchFaces.collectAsStateWithLifecycle()
    val worn by controller.currentWatchFace.collectAsStateWithLifecycle()
    val status by controller.watchFace.collectAsStateWithLifecycle()
    val conn by controller.connection.collectAsStateWithLifecycle()
    // A face removed while its page is open keeps its picture and name here.
    val face = store.face(id)
    val now = others.firstOrNull { it.id == id }
    var kept by remember(id) { mutableStateOf(now) }
    if (now != null) kept = now
    val title = now?.name ?: face?.name ?: kept?.title ?: "Face $id"
    val picture = face?.picture ?: kept?.picture
    var halo by remember(id) { mutableStateOf<Color?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    // Opened from the list of faces on the watch: the store may know it, and then it can be put back after a removal.
    LaunchedEffect(id) { if (face == null) controller.openFaceShelf(FaceStore.ALL) }
    val connected = conn.state == LinkState.CONNECTED
    val free = connected && status.sending == null
    val sendingThis = status.sending != null && status.sending == face?.name

    ScrollPage {
        WatchHeader("", onBack = { nav.pop() }) {
            val liked = store.liked.any { it.id == id }
            if (face != null) IconButton({ controller.likeFace(face, !liked) }) { LikeIcon(liked, 25.dp) }
        }
        OnWatch(halo ?: c.inkSoft) { m -> FaceArt(picture, title, m) { halo = it } }
        Gap(20)
        Column(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = HL.type.title, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            face?.maker?.let { Gap(3); Centred("by $it") }
            Gap(8)
            StateChip(when { worn == id -> "On your wrist now"; now != null -> "On the watch"; face?.price != null -> "${face.price} in Zepp"; else -> "Not on the watch yet" }, worn == id)
            if (face != null) {
                val guess = store.guess(id)
                Gap(14); if (guess != null) Text("Your score", style = HL.type.label, color = c.inkSoft)
                Stars(store.scored.firstOrNull { it.face.id == id }?.stars) { controller.scoreFace(face, it) }
                if (guess != null) { Gap(8)
                    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "The models give it ${tenth(guess.stars)} stars" }, verticalAlignment = Alignment.CenterVertically) {
                        Text("Models' score", style = HL.type.label, color = c.inkSoft); Spacer(Modifier.width(8.dp))
                        Icon(Icons.star, null, Modifier.size(15.dp), tint = c.inkSoft); Spacer(Modifier.width(3.dp)); Text(tenth(guess.stars), style = HL.type.small, color = c.ink)
                    } }
            }
            face?.about?.let { Gap(12); Text(it, style = HL.type.small, color = c.inkSoft, textAlign = TextAlign.Center) }
            Gap(20)
            when {
                worn == id && now != null -> {}
                now != null -> PillButton("Switch to it", { controller.switchWatchFace(id, title) }, Modifier.fillMaxWidth(), style = ButtonStyle.PULSE, enabled = free)
                face == null -> if (FaceStore.ALL in store.loading) Centred("Looking in the store…") else Centred("Zepp's store no longer has this face.")
                !face.free -> Centred("Only to look at here. Buy it in Zepp and it can go on the watch from Mine.")
                else -> PillButton(when { sendingThis -> "Sending… ${status.progress ?: 0}%"; status.sending != null -> "Another face is sending"; else -> "Put it on the watch" },
                    { controller.sendStoreFace(face) }, Modifier.fillMaxWidth(), style = ButtonStyle.PULSE, enabled = free)
            }
            when {
                sendingThis -> {
                    Gap(10)
                    SendProgress(status.progress ?: 0)
                    Gap(6); Centred(status.message ?: "Sending to the watch")
                }
                !connected -> { Gap(8); Centred("Connect the watch first.") }
                // Only what was said about this face: the last message may be about another.
                status.message?.let { m -> title in m || face != null && face.name in m } == true && status.sending == null -> { Gap(10); Text(status.message!!, style = HL.type.small, color = if (status.failed) c.pulse else c.ink, textAlign = TextAlign.Center) }
            }
            if (now != null) {
                Gap(10)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (now.own || !now.known) PillButton("Rename", { naming = true }, Modifier.weight(1f), style = ButtonStyle.QUIET, tall = true)
                    if (!now.own) PillButton("Remove", { removing = true }, Modifier.weight(1f), style = ButtonStyle.QUIET, enabled = free, tall = true)
                }
                if (now.own) { Gap(8); Centred("This one came with the watch, so it stays there.") }
            }
        }
        if (status.full && now == null && face != null) MakeRoom(controller, others, face)
        Gap(24)
    }
    if (naming) NameDialog(now?.name.orEmpty(), face?.name ?: "Face $id", { naming = false }) { controller.nameWatchFace(id, it); naming = false }
    if (removing) RemoveDialog(title, if (face != null) "If you want it back, it is in the face store." else "Zepp's store no longer has this face, so Heartline can't put it back.", { removing = false }) { removing = false; controller.removeWatchFace(id, title) }
}

/** A quiet line in the middle, under the watch, all of it at once. */
@Composable
private fun Centred(text: String) = Text(text, style = HL.type.small, color = HL.colors.inkSoft, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())

/** The watch was full: the faces that can go, one of which makes room for [face]. */
@Composable
private fun MakeRoom(controller: HeartlineController, others: List<OtherFace>, face: StoreFace) {
    val c = HL.colors
    var chosen by remember { mutableStateOf<OtherFace?>(null) }
    Column(Modifier.padding(horizontal = Gutter)) {
        Gap(24)
        Label("Choose one to replace")
        NavGroup {
            others.filter { !it.own }.forEachIndexed { i, f ->
                if (i > 0) HorizontalDivider(color = c.line)
                FaceRow(f, null) { chosen = f }
            }
        }
    }
    chosen?.let { f ->
        AlertDialog(onDismissRequest = { chosen = null }, containerColor = c.surface,
            title = { Text("Replace ${f.title}?", style = HL.type.section, color = c.ink) },
            text = { MutedText("${f.title} comes off the watch and ${face.name} takes its place.") },
            confirmButton = { TextButton({ chosen = null; controller.replaceWatchFace(f.id, f.title, face) }) { Text("Replace", color = c.pulse) } },
            dismissButton = { TextButton({ chosen = null }) { Text("Cancel", color = c.inkSoft) } })
    }
}

@Composable
internal fun FaceRow(f: OtherFace, trailing: (@Composable () -> Unit)?, onClick: () -> Unit) {
    val c = HL.colors
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open ${f.title}", onClick = onClick).heightIn(min = 72.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        FaceArt(f.picture, f.title, Modifier.size(54.dp))
        Spacer(Modifier.width(14.dp))
        Text(f.title, style = HL.type.bodyStrong, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
internal fun NameDialog(name: String, otherwise: String, close: () -> Unit, save: (String) -> Unit) {
    val c = HL.colors
    var text by rememberSaveable { mutableStateOf(name) }
    AlertDialog(onDismissRequest = close, containerColor = c.surface,
        title = { Text("Name this face", style = HL.type.section, color = c.ink) },
        text = {
            OutlinedTextField(text, { text = it.take(OtherFace.NAME_LENGTH) }, singleLine = true, placeholder = { Text(otherwise, color = c.inkSoft) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save(text) }))
        },
        confirmButton = { TextButton({ save(text) }) { Text("Save", color = c.pulse) } },
        dismissButton = { TextButton(close) { Text("Cancel", color = c.inkSoft) } })
}

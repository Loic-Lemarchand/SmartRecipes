package com.smartrecipes.mobile.detail

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Whatshot
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.community.PseudoDialog
import com.smartrecipes.mobile.community.photoCredit
import com.smartrecipes.mobile.cooking.AssistantEntry
import com.smartrecipes.mobile.cooking.CookingAssistantViewModel
import com.smartrecipes.mobile.cooking.CookingPanel
import com.smartrecipes.mobile.cooking.KitchenControlsViewModel
import com.smartrecipes.mobile.cooking.rememberTimerStarter
import com.smartrecipes.mobile.files.DeleteRecipeDialog
import com.smartrecipes.mobile.files.ExportSheet
import com.smartrecipes.mobile.files.PlainTextShare
import com.smartrecipes.mobile.files.RecipeFileActionsViewModel
import com.smartrecipes.mobile.files.RecipeMoreMenu
import com.smartrecipes.mobile.pinned.PinPill
import com.smartrecipes.mobile.pinned.PinnedViewModel
import com.smartrecipes.mobile.planning.PlanRecipeEntry
import com.smartrecipes.mobile.planning.PlanRecipeSheet
import com.smartrecipes.mobile.planning.PlanRecipeViewModel
import com.smartrecipes.mobile.planning.planDayChoices
import com.smartrecipes.mobile.pricing.CostDetailSheet
import com.smartrecipes.mobile.pricing.RecipeCostLine
import com.smartrecipes.mobile.pricing.formatEuro
import com.smartrecipes.mobile.safety.AiResultKind
import com.smartrecipes.mobile.safety.ReportAiButton
import com.smartrecipes.mobile.ui.components.CircleIconButton
import com.smartrecipes.mobile.ui.components.MetaTile
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.RecipeThumb
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SecondaryButton
import com.smartrecipes.mobile.ui.components.SectionLabel
import com.smartrecipes.mobile.ui.components.TopScrim
import com.smartrecipes.mobile.ui.components.formatDuration
import com.smartrecipes.shared.config.FeatureFlags
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.ImageSource
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.domain.normalization.StepQuantities
import com.smartrecipes.shared.domain.normalization.TimerDetector
import com.smartrecipes.shared.kitchen.TimerMath
import java.time.LocalDate

private enum class DetailTab { INGREDIENTS, STEPS }

/** Fiche recette (design §11.5) : portions ajustables, ingrédients cochables, étapes. */
@Composable
fun RecipeDetailScreen(
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenCommunityRecipe: (String) -> Unit = {},
    onShowLibraryTag: () -> Unit = {},
    onOpenCollection: (String) -> Unit = {},
    onOpenPremium: () -> Unit = {},
    viewModel: RecipeDetailViewModel = hiltViewModel(),
    tagActions: TagActionsViewModel = hiltViewModel(),
    controls: KitchenControlsViewModel = hiltViewModel(),
    community: RecipeCommunityViewModel = hiltViewModel(),
    fileActions: RecipeFileActionsViewModel = hiltViewModel(),
    planner: PlanRecipeViewModel = hiltViewModel(),
    pins: PinnedViewModel = hiltViewModel()
) {
    val pinnedAt by pins.pinnedAt.collectAsStateWithLifecycle()
    val fileState by fileActions.state.collectAsStateWithLifecycle()
    val tagSheet by tagActions.sheet.collectAsStateWithLifecycle()
    val openedCollection by tagActions.opened.collectAsStateWithLifecycle()
    LaunchedEffect(openedCollection) {
        openedCollection?.let { id ->
            tagActions.consumeOpened()
            onOpenCollection(id)
        }
    }
    tagSheet?.let { sheet ->
        TagActionsSheet(
            sheet,
            onShow = {
                tagActions.showInLibrary()
                onShowLibraryTag()
            },
            onCreate = tagActions::createCollection,
            onDismiss = tagActions::dismiss
        )
    }
    LaunchedEffect(fileState.deleted) { if (fileState.deleted) onBack() }
    val communityState by community.state.collectAsStateWithLifecycle()
    val variants by community.variants.collectAsStateWithLifecycle()
    val pseudo by community.pseudo.collectAsStateWithLifecycle()
    val communityMessage by community.message.collectAsStateWithLifecycle()
    val recipe by viewModel.recipe.collectAsStateWithLifecycle()
    val savedStep by viewModel.savedStep.collectAsStateWithLifecycle()
    val savedServings by viewModel.savedServings.collectAsStateWithLifecycle()
    val kitchen by controls.state.collectAsStateWithLifecycle()
    val heavyAi by viewModel.heavyAi.collectAsStateWithLifecycle()
    // Même modèle que le panneau de cuisine (même écran) : la conversation de la fiche y continue.
    val assistant: CookingAssistantViewModel = hiltViewModel()
    val assistantState by assistant.state.collectAsStateWithLifecycle()
    val canSubscribe by viewModel.canSubscribe.collectAsStateWithLifecycle()
    val workshop: RecipeWorkshopViewModel = hiltViewModel()
    val workshopState by workshop.state.collectAsStateWithLifecycle()
    val favorite by viewModel.favorite.collectAsStateWithLifecycle()
    val photoBusy by viewModel.photoBusy.collectAsStateWithLifecycle()
    val freeImages by viewModel.freeImages.collectAsStateWithLifecycle()
    val illustrating by viewModel.illustrating.collectAsStateWithLifecycle()
    val addingToShopping by viewModel.addingToShopping.collectAsStateWithLifecycle()
    val useFridge by viewModel.useFridge.collectAsStateWithLifecycle()
    val nutrition by viewModel.nutrition.collectAsStateWithLifecycle()
    val enriching by viewModel.enriching.collectAsStateWithLifecycle()
    val analyzedLocally by viewModel.analyzedLocally.collectAsStateWithLifecycle()
    val improving by viewModel.improving.collectAsStateWithLifecycle()
    val personal by viewModel.personal.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it.resolve(context))
            viewModel.consumeMessage()
        }
    }
    LaunchedEffect(communityMessage) {
        communityMessage?.let {
            snackbar.showSnackbar(it.resolve(context))
            community.consumeMessage()
        }
    }
    LaunchedEffect(fileState.message) {
        fileState.message?.let {
            snackbar.showSnackbar(it.resolve(context))
            fileActions.consumeMessage()
        }
    }
    val tagsAdded by viewModel.tagsAdded.collectAsStateWithLifecycle()
    LaunchedEffect(tagsAdded) {
        val change = tagsAdded ?: return@LaunchedEffect
        val res = context.resources
        val count = change.shownCount { res.getString(dietLabel(it)) }
        val result = if (count == 0) {
            snackbar.showSnackbar(res.getString(R.string.ai_tags_none))
        } else {
            snackbar.showSnackbar(
                res.getQuantityString(R.plurals.ai_tags_added, count, count),
                actionLabel = res.getString(R.string.planning_undo),
                duration = SnackbarDuration.Long
            )
        }
        if (result == SnackbarResult.ActionPerformed) viewModel.undoTags(change)
        viewModel.consumeTagsAdded()
    }
    var photoSheet by remember { mutableStateOf(false) }
    var collectionsSheet by rememberSaveable { mutableStateOf(false) }
    var planSheet by rememberSaveable { mutableStateOf(false) }
    val weekPlan by planner.plan.collectAsStateWithLifecycle()
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture(), viewModel::onCaptureResult)
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(viewModel::setPhoto)
    }
    val takePhoto: () -> Unit = {
        try {
            camera.launch(viewModel.newCaptureUri())
        } catch (_: ActivityNotFoundException) {
            viewModel.onCameraUnavailable()
        }
    }
    val pickPhoto: () -> Unit = {
        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val r = recipe
    if (r == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    var tab by rememberSaveable { mutableStateOf(DetailTab.INGREDIENTS) }
    val requestTimer = rememberTimerStarter { step, seconds -> controls.startTimer(r, step, seconds) }
    // Clé r.servings : un nombre de personnes ajouté ou modifié (BaseServingsDialog, éditeur) est repris.
    var picked by rememberSaveable(r.id, r.servings) { mutableStateOf<Int?>(null) }
    // Même nombre sur la fiche et dans la recette en cours : changé d'un côté, il suit de l'autre.
    val liveSession = kitchen.session?.takeIf { it.recipeId == r.id.toString() }
    val servings = shownServings(r.servings, liveSession?.servings, picked, savedServings)
    val setServings: (Int) -> Unit = {
        val people = it.coerceIn(1, MAX_SERVINGS)
        picked = people
        if (liveSession != null) controls.setServings(people)
    }
    var askBaseServings by rememberSaveable { mutableStateOf(false) }
    val userPrices by viewModel.userPrices.collectAsStateWithLifecycle()
    val priceAdjust by viewModel.priceAdjust.collectAsStateWithLifecycle()
    val cost = remember(r, servings, userPrices, priceAdjust) {
        viewModel.estimate(r, servings, userPrices, priceAdjust)
    }
    val ingredientPrices = remember(r, servings, userPrices, priceAdjust) {
        viewModel.ingredientPrices(r, servings, userPrices, priceAdjust)
    }
    var costOpen by rememberSaveable { mutableStateOf(false) }
    val shareText: () -> Unit = {
        val res = context.resources
        val labels = PlainTextShare.RecipeLabels(
            servings = { n -> res.getQuantityString(R.plurals.servings_long, n, n) },
            ingredients = res.getString(R.string.detail_tab_ingredients),
            steps = res.getString(R.string.share_steps),
            notes = res.getString(R.string.recipe_notes),
            source = { s -> res.getString(R.string.detail_source, s) }
        )
        PlainTextShare.send(
            context,
            PlainTextShare.recipe(r, servings, labels),
            subject = r.title,
            chooserTitle = res.getString(R.string.share_recipe_chooser)
        )
    }
    val checked = remember(r.id) { List(r.ingredients.size) { false }.toMutableStateList() }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 12.dp) {
                CookingActions(
                    recipe = r,
                    liveStep = liveSession?.stepIndex,
                    savedStep = savedStep,
                    onStart = { step -> controls.start(r, step, servings.takeIf { it > 0 }) },
                    onResumeLive = controls::openPanel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = ScreenPadding, vertical = 14.dp)
                )
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    val hasPhoto = r.imagePath != null || r.thumbPath != null
                    // Photo plus haute (refonte 2026-12-13), assombrie en haut pour les boutons posés dessus.
                    // Sans photo, bandeau plus bas : les ingrédients restent visibles sans défiler.
                    Box(Modifier.fillMaxWidth().height(if (hasPhoto) HERO_HEIGHT else HERO_HEIGHT_EMPTY)) {
                        RecipeThumb(
                            seed = r.id.toString(),
                            modifier = Modifier.fillMaxSize(),
                            iconSize = 72.dp,
                            cornerRadius = 0.dp,
                            imagePath = r.imagePath ?: r.thumbPath
                        )
                        if (hasPhoto) TopScrim()
                        if (photoBusy) {
                            PhotoBusyOverlay(ai = illustrating)
                        } else if (!hasPhoto) {
                            CoverShortcuts(
                                onFreePhoto = viewModel::openFreeImages,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 44.dp)
                            )
                        }
                    }
                }
                item {
                    Summary(
                        r,
                        modifier = Modifier.offset(y = (-28).dp),
                        kcal = (nutrition as? NutritionUi.Ready)?.estimate?.kcal,
                        onTag = tagActions::open,
                        enriching = enriching,
                        onSuggestTags = if (heavyAi) viewModel::suggestTags else null
                    )
                }
                item {
                    PlanRecipeEntry(
                        choices = planDayChoices(weekPlan, r.id.toString(), LocalDate.now()),
                        onOpen = { planSheet = true },
                        modifier = Modifier.offset(y = (-20).dp)
                    )
                }
                if (heavyAi) {
                    item {
                        AssistantEntry(
                            hasConversation = assistantState.recipeId == r.id.toString() &&
                                assistantState.messages.isNotEmpty(),
                            onOpen = { assistant.open(r.id.toString()) },
                            aboutRecipe = true,
                            modifier = Modifier.offset(y = (-20).dp)
                        )
                    }
                }
                // Atelier (Faitout Premium) : sans abonnement, l'entrée mène à l'offre quand elle est ouverte.
                if (heavyAi || canSubscribe) {
                    item {
                        WorkshopEntry(
                            premium = !heavyAi,
                            changes = workshopState.changeCount,
                            hasConversation = workshopState.messages.isNotEmpty(),
                            onOpen = { if (heavyAi) workshop.open(r) else onOpenPremium() },
                            modifier = Modifier.offset(y = (-20).dp)
                        )
                    }
                }
                if (analyzedLocally) {
                    item {
                        LocalAnalysisCard(
                            improving = improving,
                            onImprove = viewModel::improveWithAi,
                            modifier = Modifier.offset(
                                y = (-20).dp
                            ).padding(horizontal = ScreenPadding, vertical = 4.dp)
                        )
                    }
                }
                item {
                    TabsAndServings(
                        tab = tab,
                        stepsCount = r.steps.size,
                        onTab = { tab = it },
                        servings = servings,
                        onServings = setServings,
                        onSetBaseServings = { askBaseServings = true },
                        modifier = Modifier.offset(y = (-16).dp)
                    )
                }
                when (tab) {
                    DetailTab.INGREDIENTS -> itemsIndexed(
                        r.ingredients,
                        key = { _, ing -> ing.id.toString() }
                    ) { index, ing ->
                        val previousGroup = r.ingredients.getOrNull(index - 1)?.group
                        IngredientRow(
                            ingredient = ing,
                            groupHeader = ing.group?.takeIf { it != previousGroup },
                            quantity = IngredientText.quantity(
                                ing,
                                UnitSystem.METRIC,
                                r.servings,
                                servings.takeIf { it > 0 }
                            ),
                            checked = checked.getOrElse(index) { false },
                            onToggle = { if (index < checked.size) checked[index] = !checked[index] },
                            price = ingredientPrices[ing.id]
                        )
                    }
                    DetailTab.STEPS -> itemsIndexed(r.steps, key = { _, step -> step.id.toString() }) { index, step ->
                        // Durée enregistrée, sinon lue dans le texte (« cuire 20 min ») ; la toucher lance le minuteur.
                        val seconds = step.timerSeconds ?: TimerDetector.detect(step.text)
                        StepRow(
                            number = index + 1,
                            // Quantités citées : celles de la liste, pour le nombre de personnes affiché.
                            text = remember(r, step, servings) { StepQuantities.text(r, step, servings) },
                            timerSeconds = seconds,
                            onStartTimer = { requestTimer(index, it) },
                            last = index == r.steps.lastIndex
                        )
                    }
                }
                if (tab == DetailTab.INGREDIENTS && r.ingredients.isNotEmpty()) {
                    item {
                        AddToShoppingButton(
                            haveCount = checked.count { it },
                            adding = addingToShopping,
                            useFridge = useFridge,
                            onClick = {
                                val have = r.ingredients
                                    .filterIndexed { index, _ -> checked.getOrElse(index) { false } }
                                    .map { it.id }
                                    .toSet()
                                viewModel.addToShopping(have, servings)
                            },
                            modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp)
                        )
                    }
                    if (cost.estimated > 0) {
                        item {
                            RecipeCostLine(
                                estimate = cost,
                                onOpen = { costOpen = true },
                                modifier = Modifier.padding(horizontal = ScreenPadding)
                            )
                        }
                    }
                    item {
                        NutritionCard(
                            nutrition = nutrition,
                            // Estimer demande l'IA avancée ; une estimation déjà faite reste visible sans elle.
                            onEstimate = if (heavyAi) viewModel::estimateNutrition else null,
                            modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp)
                        )
                    }
                }
                val emptyList = if (tab == DetailTab.INGREDIENTS) r.ingredients.isEmpty() else r.steps.isEmpty()
                if (emptyList) {
                    item {
                        Text(
                            if (tab == DetailTab.INGREDIENTS) {
                                stringResource(R.string.detail_no_ingredients)
                            } else {
                                stringResource(R.string.detail_no_steps)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 16.dp)
                        )
                    }
                }
                r.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                    item {
                        RecipeNotesCard(
                            notes,
                            modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp)
                        )
                    }
                }
                (r.sourceName ?: sourceHost(r.sourceUrl))?.let { source ->
                    item {
                        Text(
                            stringResource(R.string.detail_source, source),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(horizontal = ScreenPadding, vertical = 16.dp)
                                .sourceLink(r.sourceUrl, stringResource(R.string.open_source_page), uriHandler)
                        )
                    }
                }
                item {
                    PersonalNotesCard(
                        personal = personal,
                        onRate = viewModel::rate,
                        onSaveNotes = viewModel::saveNotes,
                        modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp)
                    )
                }
                item {
                    ProvenanceLine(r, analyzedLocally, modifier = Modifier.padding(horizontal = ScreenPadding))
                }
                if (FeatureFlags.COMMUNITY_IN_APP) {
                    item {
                        CommunityCard(
                            state = communityState,
                            outdated = communityState.publication?.outdatedBy(r.updatedAt) == true,
                            onPublish = community::publish,
                            onVariants = community::openVariants,
                            onRetry = community::refresh,
                            modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp),
                            onOpenPublic = { id -> onOpenCommunityRecipe(id.toString()) }
                        )
                    }
                }
            }
            CircleIconButton(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.back),
                onClick = onBack,
                bordered = false,
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(start = 16.dp, top = 8.dp)
            )
            CircleIconButton(
                if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = stringResource(if (favorite) R.string.favorite_remove else R.string.favorite_add),
                onClick = viewModel::toggleFavorite,
                bordered = false,
                contentColor = if (favorite) MaterialTheme.colorScheme.error else null,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(end = 184.dp, top = 8.dp)
            )
            CircleIconButton(
                Icons.Outlined.CameraAlt,
                contentDescription = stringResource(R.string.photo_sheet_title),
                onClick = { photoSheet = true },
                bordered = false,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(end = 128.dp, top = 8.dp)
            )
            CircleIconButton(
                Icons.Rounded.Edit,
                contentDescription = stringResource(R.string.detail_edit),
                onClick = { onEdit(r.id.toString()) },
                bordered = false,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(end = 72.dp, top = 8.dp)
            )
            RecipeMoreMenu(
                onExport = fileActions::export,
                onDelete = fileActions::askDelete,
                onShareText = shareText,
                onCollections = { collectionsSheet = true },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(end = 16.dp, top = 8.dp)
            )
            // « À faire » (2027-01-01) : sous les boutons, avec son nom, pour qu'on le trouve.
            PinPill(
                pinned = r.id in pinnedAt,
                onToggle = { pins.toggle(r.id) },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(end = 16.dp, top = 60.dp)
            )
        }
    }

    if (askBaseServings) {
        BaseServingsDialog(
            onConfirm = {
                askBaseServings = false
                viewModel.setBaseServings(it)
            },
            onDismiss = { askBaseServings = false }
        )
    }

    if (collectionsSheet) {
        RecipeCollectionsSheet(recipeId = r.id, onDismiss = { collectionsSheet = false })
    }

    if (planSheet) {
        PlanRecipeSheet(
            recipe = r,
            servings = servings.takeIf { it > 0 },
            onDismiss = { planSheet = false },
            viewModel = planner
        )
    }

    if (fileState.confirmDelete) {
        DeleteRecipeDialog(
            deleting = fileState.deleting,
            onConfirm = fileActions::delete,
            onDismiss = fileActions::dismissDelete
        )
    }
    fileState.exported?.let {
        ExportSheet(file = it, onSave = fileActions::saveExport, onDismiss = fileActions::dismissExport)
    }

    if (costOpen) {
        CostDetailSheet(
            estimate = cost,
            userPrices = userPrices,
            onSetPrice = viewModel::setUserPrice,
            onDismiss = { costOpen = false }
        )
    }

    if (photoSheet) {
        PhotoSheet(
            hasPhoto = r.imagePath != null || r.thumbPath != null,
            onDismiss = { photoSheet = false },
            onTakePhoto = takePhoto,
            onPick = pickPhoto,
            onFreePhoto = viewModel::openFreeImages,
            onRemove = viewModel::removePhoto
        )
    }
    freeImages?.let { state ->
        FreeImagePickerSheet(
            state = state,
            thumbnail = viewModel::freeThumbnail,
            onSearch = viewModel::searchFreeImages,
            onPick = viewModel::useFreeImage,
            onMore = viewModel::moreFreeImages,
            onDismiss = viewModel::closeFreeImages
        )
    }

    VariantsSheet(
        ui = variants,
        onDismiss = community::closeVariants,
        onOpen = { id ->
            community.closeVariants()
            onOpenCommunityRecipe(id.toString())
        }
    )
    if (communityState.askPseudo) {
        PseudoDialog(
            initial = pseudo,
            askRules = true,
            saving = communityState.savingPseudo,
            error = communityState.pseudoError,
            onConfirm = community::confirmPseudo,
            onDismiss = community::dismissPseudo
        )
    }

    // Assistant sans commencer la recette ; quand le panneau de cuisine est ouvert, c'est lui qui le montre.
    val panelShown = kitchen.panelOpen && kitchen.session?.recipeId == r.id.toString()
    val assistantShown = assistantState.open && assistantState.recipeId == r.id.toString()
    if (heavyAi && assistantShown && !panelShown) {
        RecipeAssistantSheet(
            recipe = r,
            assistant = assistant,
            state = assistantState,
            controls = controls,
            servings = servings.takeIf { it > 0 },
            onServings = setServings
        )
    }

    if (heavyAi && workshopState.open && !panelShown) RecipeWorkshopSheet(recipe = r, viewModel = workshop)

    // Recette en cours, en plein écran par-dessus la fiche.
    CookingPanel(recipe = r, controls = controls)
}

/**
 * Nombre de personnes de la fiche (0 : inconnu) : celui de la recette en cours [live], sinon celui
 * choisi ici, sinon celui d'une cuisine à reprendre [saved], sinon celui de la recette [base].
 */
internal fun shownServings(base: Int?, live: Int?, picked: Int?, saved: Int?): Int =
    if (base == null) 0 else live ?: picked ?: saved ?: base

/**
 * Bouton principal de la fiche : commencer, ou reprendre là où l'on s'était arrêté (étape en cours
 * sur cet appareil, ou enregistrée depuis un autre), avec « Recommencer » à côté.
 */
@Composable
private fun CookingActions(
    recipe: Recipe,
    liveStep: Int?,
    savedStep: Int?,
    onStart: (step: Int) -> Unit,
    onResumeLive: () -> Unit,
    modifier: Modifier = Modifier
) {
    val count = recipe.steps.size
    val resumeStep = (liveStep ?: savedStep)?.takeIf { count > 0 }?.coerceIn(0, count - 1)
    if (resumeStep == null) {
        PrimaryButton(
            stringResource(R.string.detail_start_cooking),
            onClick = { onStart(0) },
            enabled = count > 0,
            icon = Icons.Rounded.PlayArrow,
            modifier = modifier
        )
        return
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SecondaryButton(stringResource(R.string.detail_restart), onClick = { onStart(0) })
        PrimaryButton(
            stringResource(R.string.detail_resume_step, resumeStep + 1, count),
            onClick = { if (liveStep != null) onResumeLive() else onStart(resumeStep) },
            icon = Icons.Rounded.PlayArrow,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
internal fun Summary(
    r: Recipe,
    modifier: Modifier = Modifier,
    kcal: Int? = null,
    onTag: (String) -> Unit = {},
    enriching: Boolean = false,
    onSuggestTags: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(start = ScreenPadding, end = ScreenPadding, top = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        val origin = listOfNotNull(
            r.sourceName,
            r.cookedCount.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.detail_cooked_times, it, it) },
            kcal?.let { stringResource(R.string.detail_kcal, it) }
        ).joinToString(" · ")
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (origin.isNotEmpty()) {
                Text(
                    origin,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(r.title, style = MaterialTheme.typography.headlineLarge)
            RecipeTags(
                r,
                onTag = onTag,
                suggesting = enriching,
                onSuggest = onSuggestTags,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        val tiles = listOfNotNull(
            r.prepTimeMin?.let {
                Triple(Icons.Outlined.Schedule, stringResource(R.string.time_prep), formatDuration(it))
            },
            r.cookTimeMin?.let {
                Triple(Icons.Outlined.Whatshot, stringResource(R.string.time_cook), formatDuration(it))
            },
            r.totalTimeMin
                ?.takeIf { r.prepTimeMin == null && r.cookTimeMin == null }
                ?.let { Triple(Icons.Outlined.Timer, stringResource(R.string.time_total), formatDuration(it)) },
            r.difficulty?.let {
                val level = stringResource(difficultyLabel(it))
                Triple(Icons.Outlined.BarChart, stringResource(R.string.difficulty), level)
            }
        )
        if (tiles.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tiles.forEach { (icon, label, value) ->
                    MetaTile(label, value, modifier = Modifier.weight(1f), icon = icon)
                }
            }
        }
        r.description?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TabsAndServings(
    tab: DetailTab,
    stepsCount: Int,
    onTab: (DetailTab) -> Unit,
    servings: Int,
    onServings: (Int) -> Unit,
    onSetBaseServings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(4.dp)
        ) {
            Segment(stringResource(R.string.detail_tab_ingredients), selected = tab == DetailTab.INGREDIENTS) {
                onTab(DetailTab.INGREDIENTS)
            }
            Segment(stringResource(R.string.detail_tab_steps, stepsCount), selected = tab == DetailTab.STEPS) {
                onTab(DetailTab.STEPS)
            }
        }
        Box(Modifier.weight(1f))
        if (servings > 0) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { onServings(servings - 1) }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Rounded.Remove,
                        contentDescription = stringResource(R.string.detail_fewer_servings),
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    pluralStringResource(R.plurals.servings_short, servings, servings),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.widthIn(min = 52.dp)
                )
                IconButton(onClick = { onServings(servings + 1) }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.detail_more_servings),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        } else {
            // Recette sans nombre de personnes : le préciser une fois, ensuite le sélecteur apparaît.
            Surface(
                onClick = onSetBaseServings,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 12.dp, end = 14.dp, top = 9.dp, bottom = 9.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        stringResource(R.string.detail_set_servings),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }
        }
    }
}

/** Onglet du sélecteur Ingrédients / Étapes : pilule basilic quand il est choisi, couleurs animées. */
@Composable
private fun Segment(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        if (selected) colors.primary else colors.surfaceContainer,
        label = "segmentContainer"
    )
    val content by animateColorAsState(
        if (selected) colors.onPrimary else colors.onSurfaceVariant,
        label = "segmentContent"
    )
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = container,
        contentColor = content
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
        )
    }
}

@Composable
private fun IngredientRow(
    ingredient: Ingredient,
    groupHeader: String?,
    quantity: String,
    checked: Boolean,
    onToggle: () -> Unit,
    price: Double? = null
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = ScreenPadding)) {
        groupHeader?.let { SectionLabel(it, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable(onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = { onToggle() },
                colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
            )
            val name = listOfNotNull(ingredient.name, ingredient.note).joinToString(", ")
            Text(
                name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = if (checked) colors.onSurfaceVariant else colors.onSurface,
                textDecoration = if (checked) TextDecoration.LineThrough else null
            )
            if (quantity.isNotEmpty() || price != null) {
                Column(horizontalAlignment = Alignment.End) {
                    if (quantity.isNotEmpty()) {
                        Text(
                            quantity,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (checked) colors.onSurfaceVariant else colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    // Prix estimé de l'ingrédient pour ces portions (moyenne nationale), 2026-12-07.
                    price?.let {
                        Text(
                            stringResource(R.string.price_total, formatEuro(it)),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/**
 * Étape numérotée (refonte 2026-12-13) : pastille basilic reliée à la suivante par un trait fin,
 * comme une frise ; la durée lue dans le texte lance le minuteur.
 */
@Composable
private fun StepRow(number: Int, text: String, timerSeconds: Int?, onStartTimer: (Int) -> Unit, last: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "$number",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
            if (!last) {
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .width(2.dp)
                        .weight(1f)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 14.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            timerSeconds?.takeIf { it > 0 }?.let {
                val label = stringResource(R.string.timer_start_with, TimerMath.formatClock(it))
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .clickable(onClickLabel = label) { onStartTimer(it) }
                        .semantics { contentDescription = label }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.Timer,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        formatDuration((it + 59) / 60),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }
    }
}

private val HERO_HEIGHT = 340.dp
private val HERO_HEIGHT_EMPTY = 240.dp

private fun difficultyLabel(d: Difficulty): Int = when (d) {
    Difficulty.EASY -> R.string.difficulty_easy
    Difficulty.MEDIUM -> R.string.difficulty_medium
    Difficulty.HARD -> R.string.difficulty_hard
}

private const val MAX_SERVINGS = 50

/**
 * Provenance montrée sous la recette : crédit d'une photo libre, mention d'une illustration ou d'une
 * recette de l'IA, avec « Signaler ce résultat » (règle Google Play sur le contenu généré par l'IA).
 */
@Composable
private fun ProvenanceLine(r: Recipe, analyzedLocally: Boolean, modifier: Modifier = Modifier) {
    val credit = r.imageCredit
    val invented = r.sourceName?.let { it.contains("Invented", true) || it.contains("Inventée", true) } == true
    val hasPhoto = r.imagePath != null || r.thumbPath != null
    Column(modifier) {
        if (hasPhoto && credit?.source == ImageSource.FREE) {
            Text(
                photoCredit(credit.author, credit.license, credit.url),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (hasPhoto && credit?.source == ImageSource.AI) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ai_illustration_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                ReportAiButton(AiResultKind.ILLUSTRATION, excerpt = r.title, recipeId = r.id)
            }
        }
        // Recette importée et mise en forme par l'IA (AI Act) ; l'analyse sur le téléphone a son bandeau.
        if (!invented && !analyzedLocally && r.origin == Origin.IMPORTED) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ai_import_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                ReportAiButton(
                    AiResultKind.RECIPE,
                    excerpt = (listOf(r.title) + r.ingredients.map { it.name } + r.steps.map { it.text })
                        .joinToString("\n"),
                    recipeId = r.id
                )
            }
        }
        if (invented) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ai_recipe_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                ReportAiButton(
                    AiResultKind.RECIPE,
                    excerpt = (listOf(r.title) + r.ingredients.map { it.name } + r.steps.map { it.text })
                        .joinToString("\n"),
                    recipeId = r.id
                )
            }
        }
    }
}

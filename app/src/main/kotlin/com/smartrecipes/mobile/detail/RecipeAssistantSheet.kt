package com.smartrecipes.mobile.detail

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.smartrecipes.mobile.cooking.AssistantChat
import com.smartrecipes.mobile.cooking.AssistantUi
import com.smartrecipes.mobile.cooking.CookingAssistantViewModel
import com.smartrecipes.mobile.cooking.KitchenControlsViewModel
import com.smartrecipes.mobile.cooking.KitchenGestures
import com.smartrecipes.mobile.cooking.rememberNotificationGate
import com.smartrecipes.shared.domain.model.Recipe

object RecipeAssistantTestTags {
    const val SHEET = "recipe_assistant_sheet"
}

private const val SHEET_HEIGHT = 0.9f

/**
 * Assistant ouvert depuis la fiche, sans commencer la recette (demande du 2026-12-24) : même
 * conversation que dans le panneau de cuisine (elle y continue), sans étape. Les gestes agissent
 * sur la fiche : minuteur libre (mini-barre), nombre de personnes de la fiche, et « Commencer à
 * l'étape N » qui ouvre le panneau de cuisine à cette étape.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecipeAssistantSheet(
    recipe: Recipe,
    assistant: CookingAssistantViewModel,
    state: AssistantUi,
    controls: KitchenControlsViewModel,
    servings: Int?,
    onServings: (Int) -> Unit
) {
    val withNotifications = rememberNotificationGate()
    ModalBottomSheet(
        onDismissRequest = assistant::close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag(RecipeAssistantTestTags.SHEET)
    ) {
        AssistantChat(
            recipe = recipe,
            stepIndex = null,
            viewModel = assistant,
            state = state,
            gestures = KitchenGestures(
                startTimer = { step, seconds, label ->
                    withNotifications { controls.startTimer(recipe, step ?: 0, seconds, label) }
                },
                goToStep = { step ->
                    assistant.close()
                    controls.start(recipe, step, servings)
                },
                setServings = onServings
            ),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(SHEET_HEIGHT)
                .navigationBarsPadding()
                .imePadding()
        )
    }
}

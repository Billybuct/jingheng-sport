package com.myobalance.duo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/** Capture lifecycle only: reuse the model's pause/boundary handling, never save or resume. */
@Composable
internal fun SportTrainingLifecycle(model:SportModel,training:Boolean){
    PauseOnBackground(model::background)
    // Bind to the root route, not AnimatedContent's outgoing screen lifetime.
    if(training)DisposableEffect(model){
        onDispose{if(model.state.value.flow!=null)model.background()}
    }
}

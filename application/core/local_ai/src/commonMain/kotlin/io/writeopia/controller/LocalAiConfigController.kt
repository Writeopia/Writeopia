package io.writeopia.controller

import io.writeopia.common.utils.download.DownloadState
import io.writeopia.model.LocalAiWizardState
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.StateFlow

/**
 * Shown as the only entry of [LocalAiConfigController.modelsForUrl] when the local AI has no
 * model: a message, never a model that can be used.
 */
const val NO_LOCAL_AI_MODELS = "No models found"

interface LocalAiConfigController {

    val localAiSelectedModelState: StateFlow<String>

    val localAiUrl: StateFlow<String>

    val modelsForUrl: StateFlow<ResultData<List<String>>>

    val downloadModelState: StateFlow<ResultData<DownloadState>>

    val autoConfigureState: StateFlow<ResultData<Unit>>

    val wizardState: StateFlow<LocalAiWizardState>

    fun changeLocalAiUrl(url: String)

    fun selectLocalAiModel(model: String)

    fun retryModels()

    fun modelToDownload(model: String, onComplete: () -> Unit = {})

    fun deleteModel(model: String)

    /**
     * Fetches the Local AI configuration from the backend, detects whether Ollama or llmman is
     * running locally, configures the matching URL and downloads and selects the default model.
     */
    fun autoConfigure()

    /**
     * Opens the wizard dialog to guide users through provider detection, selection,
     * and model tier configuration.
     */
    fun openWizard()

    /**
     * Closes the wizard dialog and resets the wizard state.
     */
    fun closeWizard()

    /**
     * Saves the selected provider URL and model, then initiates the download process.
     * [onDownloadStarted] is called on the main thread once the download is queued as an AI task,
     * so it's safe to leave the screen then.
     */
    fun selectProviderAndModel(
        providerUrl: String,
        modelName: String,
        onDownloadStarted: () -> Unit = {},
    )
}

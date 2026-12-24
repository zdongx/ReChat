package com.specktest.chat.di

import android.content.Context
import androidx.room.Room
import com.specktest.chat.BuildConfig
import com.specktest.chat.config.ModelConfig
import com.specktest.chat.config.SearchConfig
import com.specktest.chat.data.local.AppDatabase
import com.specktest.chat.data.local.MIGRATION_1_2
import com.specktest.chat.data.local.MIGRATION_2_3
import com.specktest.chat.data.local.MIGRATION_3_4
import com.specktest.chat.data.local.RoomTransactionRunner
import com.specktest.chat.data.prefs.AppPreferencesDataStore
import com.specktest.chat.data.remote.ModelApiService
import com.specktest.chat.data.remote.ModelCompletionClient
import com.specktest.chat.data.remote.ModelStreamClient
import com.specktest.chat.data.remote.OpenAiCompatModelCompletionClient
import com.specktest.chat.data.remote.OpenAiCompatModelStreamClient
import com.specktest.chat.data.remote.SearchClient
import com.specktest.chat.data.remote.TavilySearchClient
import com.specktest.chat.data.repository.ChatRepositoryImpl
import com.specktest.chat.data.repository.ContextSummaryGenerator
import com.specktest.chat.domain.repository.ChatRepository
import com.specktest.chat.domain.tasks.OpenAiTaskPlanner
import com.specktest.chat.domain.tools.CalculatorTool
import com.specktest.chat.domain.tools.CurrentTimeTool
import com.specktest.chat.domain.tools.ToolRegistry
import com.specktest.chat.domain.tools.WebSearchTool
import com.specktest.chat.logging.AndroidAppLogger
import com.specktest.chat.logging.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    private val applicationContext: Context = context.applicationContext

    private val database: AppDatabase = Room.databaseBuilder(
        applicationContext,
        AppDatabase::class.java,
        "specktest.db",
    ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build()

    private val preferences = AppPreferencesDataStore(applicationContext)

    val logger: AppLogger = AndroidAppLogger

    val modelConfig: ModelConfig = ModelConfig.fromBuildConfig(
        baseUrl = BuildConfig.MODEL_BASE_URL,
        modelName = BuildConfig.MODEL_NAME,
        apiKey = BuildConfig.MODEL_API_KEY,
        contextWindowRaw = BuildConfig.MODEL_CONTEXT_WINDOW,
    )

    val searchConfig: SearchConfig = SearchConfig.fromBuildConfig(
        baseUrlRaw = BuildConfig.SEARCH_API_BASE_URL,
        apiKeyRaw = BuildConfig.SEARCH_API_KEY,
    )

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val searchClient: SearchClient = TavilySearchClient(searchConfig, okHttpClient)

    private val toolRegistry: ToolRegistry = ToolRegistry(
        listOf(
            CalculatorTool(),
            CurrentTimeTool(),
            WebSearchTool(searchClient),
        ),
    )

    private val retrofitBaseUrl: String =
        modelConfig.baseUrl.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: "http://localhost/"

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl(retrofitBaseUrl)
        .client(okHttpClient)
        .callbackExecutor(Executor { it.run() })
        .build()

    private val api: ModelApiService = retrofit.create(ModelApiService::class.java)

    private val streamClient: ModelStreamClient = OpenAiCompatModelStreamClient(api, logger)

    private val completionClient: ModelCompletionClient =
        OpenAiCompatModelCompletionClient(api, logger)

    private val taskPlanner = OpenAiTaskPlanner(modelConfig, completionClient)

    private val transactionRunner = RoomTransactionRunner(database)

    val chatRepository: ChatRepository = ChatRepositoryImpl(
        conversationDao = database.conversationDao(),
        messageDao = database.messageDao(),
        preferences = preferences,
        modelConfig = modelConfig,
        streamClient = streamClient,
        transactionRunner = transactionRunner,
        logger = logger,
        summaryDao = database.contextSummaryDao(),
        summaryGenerator = ContextSummaryGenerator(completionClient),
        toolInvocationDao = database.toolInvocationDao(),
        toolRegistry = toolRegistry,
        taskPlanDao = database.taskPlanDao(),
        taskStepDao = database.taskStepDao(),
        taskPlanner = taskPlanner,
    )

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun initialize() {
        applicationScope.launch {
            runCatching { chatRepository.markGeneratingAsInterrupted() }
                .onFailure { error ->
                    logger.error(
                        "startup_recovery_failed",
                        error,
                        mapOf("errorType" to error::class.simpleName),
                    )
                }
        }
    }
}

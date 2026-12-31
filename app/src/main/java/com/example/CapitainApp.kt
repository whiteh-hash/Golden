package com.example

import android.app.Application
import com.example.brain.OpenRouterClient
import com.example.data.CapitainDatabase
import com.example.data.CapitainRepository
import com.example.scraper.WebScraperEngine
import com.example.security.SecureTokenStore
import com.example.shizuku.ShizukuGateway
import com.example.tools.ToolBus
import com.example.voice.VoiceEngine

class CapitainApp : Application() {
    lateinit var tokenStore: SecureTokenStore
        private set
    lateinit var database: CapitainDatabase
        private set
    lateinit var repository: CapitainRepository
        private set
    lateinit var shizukuGateway: ShizukuGateway
        private set
    lateinit var scraperEngine: WebScraperEngine
        private set
    lateinit var openRouterClient: OpenRouterClient
        private set
    lateinit var toolBus: ToolBus
        private set
    lateinit var voiceEngine: VoiceEngine
        private set

    override fun onCreate() {
        super.onCreate()
        tokenStore = SecureTokenStore(this)
        database = CapitainDatabase.getInstance(this)
        repository = CapitainRepository(database)
        shizukuGateway = ShizukuGateway(this)
        scraperEngine = WebScraperEngine(this, repository)
        openRouterClient = OpenRouterClient()
        toolBus = ToolBus(this, shizukuGateway, scraperEngine, repository)
        voiceEngine = VoiceEngine(this)
    }
}

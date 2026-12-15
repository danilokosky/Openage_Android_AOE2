package com.openage.android.engine.assets

import com.openage.android.engine.gamestate.EntityKind
import com.openage.android.engine.gamestate.MapBiome
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class CampaignObjectiveType {
    DESTROY_ALL_ENEMIES,
    TRAIN_ARMY,
    GATHER_RESOURCES,
    BUILD_CASTLE_OR_TOWER,
    PROTECT_HERO_AND_CONQUER
}

data class CampaignMissionSpec(
    val campaignId: String,
    val missionNumber: Int,
    val titlePtBr: String,
    val subtitlePtBr: String,
    val briefingPtBr: String,
    val objectiveLabelPtBr: String,
    val objectiveType: CampaignObjectiveType,
    val objectiveTarget: Int = 1,
    val heroName: String,
    val heroSpriteSlug: String,
    val seed: Long,
    val startWood: Int = 300,
    val startFood: Int = 300,
    val startGold: Int = 200,
    val startStone: Int = 150,
    val startingArmy: List<EntityKind> = listOf(EntityKind.SWORDSMAN, EntityKind.SWORDSMAN, EntityKind.ARCHER),
    val enemyStrength: Int = 1,
    val movieRelativePath: String? = null
)

data class ClassicCampaign(
    val id: String,
    val titlePtBr: String,
    val subtitlePtBr: String,
    val iconRelativePath: String,
    val portraitRelativePath: String,
    val backgroundRelativePath: String,
    val campaignArchivePath: String,
    val jsonMetadataPath: String,
    val introMoviePath: String,
    val missions: List<CampaignMissionSpec>
)

data class Aoe2CampaignArchiveHeader(
    val version: String,
    val name: String,
    val scenarioNames: List<String>
)

/**
 * Pure Kotlin catalog and archive reader for the 5 Classic Age of Empires II: Age of Kings campaigns
 * (William Wallace, Joana d'Arc, Saladino, Genghis Khan, Barbarossa).
 */
object CampaignCatalog {

    fun biomeForCampaign(campaignId: String): MapBiome = when (campaignId.lowercase()) {
        "cam1" -> MapBiome.HIGHLANDS
        "cam2" -> MapBiome.RIVER_FORTRESS
        "cam3" -> MapBiome.DESERT_OASIS
        "cam4" -> MapBiome.STEPPES
        "cam5" -> MapBiome.ALPINE_VALLEY
        else -> MapBiome.HIGHLANDS
    }

    fun biomeForMapName(mapName: String): MapBiome = when {
        mapName.contains("Arábia", ignoreCase = true) || mapName.contains("Hattin", ignoreCase = true) -> MapBiome.DESERT_OASIS
        mapName.contains("Terras Altas", ignoreCase = true) -> MapBiome.HIGHLANDS
        mapName.contains("Floresta", ignoreCase = true) -> MapBiome.ALPINE_VALLEY
        mapName.contains("Reno", ignoreCase = true) -> MapBiome.RIVER_FORTRESS
        else -> MapBiome.HIGHLANDS
    }

    val classicCampaigns: List<ClassicCampaign> = listOf(
        ClassicCampaign(
            id = "cam1",
            titlePtBr = "William Wallace",
            subtitlePtBr = "Campanha de Aprendizagem • Escócia (1297)",
            iconRelativePath = "widgetui/textures/campaign/campaign_selection/campaign_icons/01_william_wallace_normal.png",
            portraitRelativePath = "widgetui/textures/campaign/cam1/wallace.dds",
            backgroundRelativePath = "widgetui/textures/campaign/cam1/wallace_background.dds",
            campaignArchivePath = "resources/_common/campaign/cam1.aoe2campaign.gpv",
            jsonMetadataPath = "resources/_common/campaign/cam1.json",
            introMoviePath = "resources/br/campaign/movies/cm1.wmv",
            missions = listOf(
                CampaignMissionSpec(
                    campaignId = "cam1",
                    missionNumber = 1,
                    titlePtBr = "1. Marchando e Lutando",
                    subtitlePtBr = "Terras Altas da Escócia",
                    briefingPtBr = "Os ingleses avançam sobre as vilas escocesas. Conduza William Wallace e sua milícia para expulsar os invasores das colinas.",
                    objectiveLabelPtBr = "Derrote os invasores ingleses mantendo William Wallace vivo.",
                    objectiveType = CampaignObjectiveType.PROTECT_HERO_AND_CONQUER,
                    heroName = "William Wallace",
                    heroSpriteSlug = "u_inf_hero_wallace",
                    seed = 12971L,
                    startWood = 350,
                    startFood = 350,
                    startGold = 200,
                    startingArmy = listOf(EntityKind.SWORDSMAN, EntityKind.SWORDSMAN, EntityKind.SWORDSMAN),
                    enemyStrength = 1,
                    movieRelativePath = "resources/br/campaign/movies/cm1.wmv"
                ),
                CampaignMissionSpec(
                    campaignId = "cam1",
                    missionNumber = 2,
                    titlePtBr = "2. Alimentando o Exército",
                    subtitlePtBr = "Acampamento Escocês",
                    briefingPtBr = "Um exército marcha sobre o próprio estômago. Colete alimentos, madeira e ouro para sustentar a rebelião escocesa.",
                    objectiveLabelPtBr = "Acumule 600 de Comida e 400 de Madeira.",
                    objectiveType = CampaignObjectiveType.GATHER_RESOURCES,
                    objectiveTarget = 600,
                    heroName = "William Wallace",
                    heroSpriteSlug = "u_inf_hero_wallace",
                    seed = 12972L,
                    startWood = 220,
                    startFood = 220,
                    startGold = 150,
                    enemyStrength = 1
                ),
                CampaignMissionSpec(
                    campaignId = "cam1",
                    missionNumber = 3,
                    titlePtBr = "3. Treinando as Tropas",
                    subtitlePtBr = "Quartel das Terras Altas",
                    briefingPtBr = "Construa um Quartel e treine novos soldados para defender a fronteira contra patrulhas inimigas.",
                    objectiveLabelPtBr = "Treine pelo menos 6 unidades militares e derrote o inimigo.",
                    objectiveType = CampaignObjectiveType.TRAIN_ARMY,
                    objectiveTarget = 6,
                    heroName = "William Wallace",
                    heroSpriteSlug = "u_inf_hero_wallace",
                    seed = 12973L,
                    startWood = 400,
                    startFood = 400,
                    startGold = 250,
                    enemyStrength = 1
                ),
                CampaignMissionSpec(
                    campaignId = "cam1",
                    missionNumber = 4,
                    titlePtBr = "4. Pesquisa e Tecnologia",
                    subtitlePtBr = "Vale de Lanark",
                    briefingPtBr = "Fortifique a vila escocesa com torres e casas para resistir ao avanço inglês.",
                    objectiveLabelPtBr = "Construa uma Torre de Vigia ou Castelo e proteja sua base.",
                    objectiveType = CampaignObjectiveType.BUILD_CASTLE_OR_TOWER,
                    objectiveTarget = 1,
                    heroName = "William Wallace",
                    heroSpriteSlug = "u_inf_hero_wallace",
                    seed = 12974L,
                    startWood = 420,
                    startFood = 360,
                    startGold = 220,
                    startStone = 260,
                    enemyStrength = 2
                ),
                CampaignMissionSpec(
                    campaignId = "cam1",
                    missionNumber = 5,
                    titlePtBr = "5. A Batalha de Stirling",
                    subtitlePtBr = "Ponte de Stirling",
                    briefingPtBr = "O exército inglês está reunido além do rio. Reúna os clãs e destrua o acampamento inimigo em Stirling.",
                    objectiveLabelPtBr = "Destrua todas as forças inglesas na região de Stirling.",
                    objectiveType = CampaignObjectiveType.DESTROY_ALL_ENEMIES,
                    heroName = "William Wallace",
                    heroSpriteSlug = "u_inf_hero_wallace",
                    seed = 12975L,
                    startWood = 450,
                    startFood = 450,
                    startGold = 300,
                    startingArmy = listOf(EntityKind.SWORDSMAN, EntityKind.SWORDSMAN, EntityKind.ARCHER, EntityKind.CAVALRY),
                    enemyStrength = 2
                ),
                CampaignMissionSpec(
                    campaignId = "cam1",
                    missionNumber = 6,
                    titlePtBr = "6. Forjando uma Aliança",
                    subtitlePtBr = "Colinas de Perth",
                    briefingPtBr = "Os clãs precisam se unir. Expanda seu exército e limpe as estradas dominadas pelos ingleses.",
                    objectiveLabelPtBr = "Derrote as guarnições inglesas mantendo Wallace vivo.",
                    objectiveType = CampaignObjectiveType.PROTECT_HERO_AND_CONQUER,
                    heroName = "William Wallace",
                    heroSpriteSlug = "u_inf_hero_wallace",
                    seed = 12976L,
                    startWood = 500,
                    startFood = 500,
                    startGold = 350,
                    enemyStrength = 2
                ),
                CampaignMissionSpec(
                    campaignId = "cam1",
                    missionNumber = 7,
                    titlePtBr = "7. A Batalha de Falkirk",
                    subtitlePtBr = "Castelo de Falkirk",
                    briefingPtBr = "A batalha decisiva pela Escócia chegou. Erga suas defesas, convoque o exército escocês e derrube a fortaleza inglesa.",
                    objectiveLabelPtBr = "Destrua a fortaleza inglesa em Falkirk.",
                    objectiveType = CampaignObjectiveType.DESTROY_ALL_ENEMIES,
                    heroName = "William Wallace",
                    heroSpriteSlug = "u_inf_hero_wallace",
                    seed = 12977L,
                    startWood = 600,
                    startFood = 600,
                    startGold = 450,
                    startStone = 350,
                    startingArmy = listOf(EntityKind.SWORDSMAN, EntityKind.SWORDSMAN, EntityKind.ARCHER, EntityKind.ARCHER, EntityKind.CAVALRY),
                    enemyStrength = 3
                )
            )
        ),
        ClassicCampaign(
            id = "cam2",
            titlePtBr = "Joana d'Arc",
            subtitlePtBr = "Guerra dos Cem Anos • França (1429)",
            iconRelativePath = "widgetui/textures/campaign/campaign_selection/campaign_icons/02_joan_normal.png",
            portraitRelativePath = "widgetui/textures/campaign/cam2/joanofarc.dds",
            backgroundRelativePath = "widgetui/textures/campaign/cam2/joan_background.dds",
            campaignArchivePath = "resources/_common/campaign/cam2.aoe2campaign",
            jsonMetadataPath = "resources/_common/campaign/cam2.json",
            introMoviePath = "resources/br/campaign/movies/cm2.wmv",
            missions = listOf(
                CampaignMissionSpec("cam2", 1, "1. Uma Improvável Messias", "Estrada para Chinon", "Escolta Joana d'Arc em segurança e derrote as emboscadas borgonhesas.", "Mantenha Joana d'Arc viva e destrua os inimigos.", CampaignObjectiveType.PROTECT_HERO_AND_CONQUER, 1, "Joana d'Arc", "u_inf_hero_joan", 14291L, 380, 380, 260, 180, listOf(EntityKind.CAVALRY, EntityKind.SWORDSMAN, EntityKind.ARCHER), 1, "resources/br/campaign/movies/cm2.wmv"),
                CampaignMissionSpec("cam2", 2, "2. A Donzela de Orleães", "Cerco de Orleães", "Rompa o cerco inglês sobre Orleães com a cavalaria francesa.", "Destrua o acampamento inglês que sitia Orleães.", CampaignObjectiveType.DESTROY_ALL_ENEMIES, 1, "Joana d'Arc", "u_cav_hero_joan", 14292L, 480, 480, 320, 220, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.SWORDSMAN, EntityKind.ARCHER), 2),
                CampaignMissionSpec("cam2", 3, "3. A Limpeza do Loire", "Vale do Rio Loire", "Recupere os castelos ao longo do rio Loire sob comando de La Hire e Joana.", "Conquiste a região destruindo todas as forças inglesas.", CampaignObjectiveType.PROTECT_HERO_AND_CONQUER, 1, "Joana d'Arc", "u_cav_hero_joan", 14293L, 520, 520, 360, 260, listOf(EntityKind.CAVALRY, EntityKind.SWORDSMAN, EntityKind.ARCHER, EntityKind.ARCHER), 2),
                CampaignMissionSpec("cam2", 4, "4. A Ascensão", "Caminho de Reims", "Abra caminho até Reims para a coroação do Delfim.", "Treine um exército de 8 soldados e derrote os bloqueios.", CampaignObjectiveType.TRAIN_ARMY, 8, "Joana d'Arc", "u_cav_hero_joan", 14294L, 550, 550, 400, 280, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.ARCHER), 2),
                CampaignMissionSpec("cam2", 5, "5. O Cerco de Paris", "Portões de Paris", "Marche sobre Paris e enfrente a guarnição borgonhesa.", "Mantenha Joana viva e elimine os defensores inimigos.", CampaignObjectiveType.PROTECT_HERO_AND_CONQUER, 1, "Joana d'Arc", "u_cav_hero_joan", 14295L, 600, 600, 450, 300, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.SWORDSMAN, EntityKind.ARCHER), 3),
                CampaignMissionSpec("cam2", 6, "6. Uma Mártir Perfeita", "Batalha de Castillon", "Vingue Joana d'Arc e encerre a Guerra dos Cem Anos com vitória francesa.", "Destrua todas as forças inglesas em Castillon.", CampaignObjectiveType.DESTROY_ALL_ENEMIES, 1, "La Hire", "u_cav_hero_frankish_paladin", 14296L, 680, 680, 500, 380, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.SWORDSMAN, EntityKind.ARCHER, EntityKind.ARCHER), 3)
            )
        ),
        ClassicCampaign(
            id = "cam3",
            titlePtBr = "Saladino",
            subtitlePtBr = "As Cruzadas • Oriente Médio (1187)",
            iconRelativePath = "widgetui/textures/campaign/campaign_selection/campaign_icons/03_saladin_normal.png",
            portraitRelativePath = "widgetui/textures/campaign/cam3/saladin.dds",
            backgroundRelativePath = "widgetui/textures/campaign/cam3/saladin_background.dds",
            campaignArchivePath = "resources/_common/campaign/cam3.aoe2campaign",
            jsonMetadataPath = "resources/_common/campaign/cam3.json",
            introMoviePath = "resources/br/campaign/movies/cm3.wmv",
            missions = listOf(
                CampaignMissionSpec("cam3", 1, "1. Um Cavaleiro Árabe", "Egito", "Defenda o Cairo e expulse os cruzados invasores.", "Destrua as forças cruzadas no Egito.", CampaignObjectiveType.DESTROY_ALL_ENEMIES, 1, "Saladino", "u_cav_hero_subotai", 11871L, 420, 420, 320, 200, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.ARCHER), 1, "resources/br/campaign/movies/cm3.wmv"),
                CampaignMissionSpec("cam3", 2, "2. Senhor da Arábia", "Deserto de Medina", "Intercepte os saqueadores de Reinaldo de Châtillon no deserto.", "Proteja Saladino e elimine os saqueadores.", CampaignObjectiveType.PROTECT_HERO_AND_CONQUER, 1, "Saladino", "u_cav_hero_subotai", 11872L, 460, 460, 360, 220, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.ARCHER), 2),
                CampaignMissionSpec("cam3", 3, "3. Os Chifres de Hattin", "Planície de Hattin", "Cerque o exército cruzado sob o sol escaldante de Hattin.", "Destrua o exército cruzado em Hattin.", CampaignObjectiveType.DESTROY_ALL_ENEMIES, 1, "Saladino", "u_cav_hero_subotai", 11873L, 520, 520, 420, 240, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.ARCHER, EntityKind.SWORDSMAN), 2),
                CampaignMissionSpec("cam3", 4, "4. O Cerco de Jerusalém", "Muralhas de Jerusalém", "Tome as torres que guardam a Cidade Santa.", "Construa uma fortificação avançada e derrube a defesa inimiga.", CampaignObjectiveType.BUILD_CASTLE_OR_TOWER, 1, "Saladino", "u_cav_hero_subotai", 11874L, 560, 560, 450, 350, listOf(EntityKind.CAVALRY, EntityKind.SWORDSMAN, EntityKind.ARCHER, EntityKind.ARCHER), 2),
                CampaignMissionSpec("cam3", 5, "5. Jihad!", "Levante", "Enfrente a Terceira Cruzada nas cidades costeiras.", "Destrua os acampamentos cruzados.", CampaignObjectiveType.DESTROY_ALL_ENEMIES, 1, "Saladino", "u_cav_hero_subotai", 11875L, 620, 620, 500, 360, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.ARCHER, EntityKind.ARCHER), 3),
                CampaignMissionSpec("cam3", 6, "6. O Leão e o Demônio", "Cerco de Acre", "Enfrente Ricardo Coração de Leão na batalha final em Acre.", "Proteja Saladino e vença o exército de Ricardo.", CampaignObjectiveType.PROTECT_HERO_AND_CONQUER, 1, "Saladino", "u_cav_hero_subotai", 11876L, 700, 700, 560, 400, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.SWORDSMAN, EntityKind.ARCHER, EntityKind.ARCHER), 3)
            )
        ),
        ClassicCampaign(
            id = "cam4",
            titlePtBr = "Genghis Khan",
            subtitlePtBr = "O Império Mongol • Estepes (1206)",
            iconRelativePath = "widgetui/textures/campaign/campaign_selection/campaign_icons/04_genghis_khan_normal.png",
            portraitRelativePath = "widgetui/textures/campaign/cam4/genghiskhan.dds",
            backgroundRelativePath = "widgetui/textures/campaign/cam4/genghis_khan_background.dds",
            campaignArchivePath = "resources/_common/campaign/cam4.aoe2campaign",
            jsonMetadataPath = "resources/_common/campaign/cam4.json",
            introMoviePath = "resources/br/campaign/movies/cm4.wmv",
            missions = listOf(
                CampaignMissionSpec("cam4", 1, "1. Crisol", "Estepes da Mongólia", "Una as tribos das estepes sob a bandeira de Temujin.", "Derrote as tribos rivais mantendo seu comandante vivo.", CampaignObjectiveType.PROTECT_HERO_AND_CONQUER, 1, "Genghis Khan", "u_cav_hero_subotai", 12061L, 420, 460, 300, 180, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.ARCHER), 1, "resources/br/campaign/movies/cm4.wmv"),
                CampaignMissionSpec("cam4", 2, "2. Uma Vida de Vingança", "Território Kara-Khitai", "Cace o traidor Kushluk através das montanhas.", "Elimine todas as forças inimigas.", CampaignObjectiveType.DESTROY_ALL_ENEMIES, 1, "Genghis Khan", "u_cav_hero_subotai", 12062L, 480, 500, 350, 200, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.CAVALRY), 2),
                CampaignMissionSpec("cam4", 3, "3. Rumo à China", "Grande Muralha", "Atravesse as defesas da Dinastia Jin e conquiste suas cidades.", "Treine uma horda de 8 guerreiros e derrube os inimigos.", CampaignObjectiveType.TRAIN_ARMY, 8, "Genghis Khan", "u_cav_hero_subotai", 12063L, 540, 540, 420, 260, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.ARCHER, EntityKind.ARCHER), 2),
                CampaignMissionSpec("cam4", 4, "4. A Horda Cavalga para o Oeste", "Império Corásmio", "Subotai e o Khan avançam contra a Pérsia e a Rússia.", "Destrua a resistência ocidental.", CampaignObjectiveType.DESTROY_ALL_ENEMIES, 1, "Subotai", "u_cav_hero_subotai", 12064L, 580, 580, 460, 280, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.ARCHER, EntityKind.SWORDSMAN), 2),
                CampaignMissionSpec("cam4", 5, "5. A Promessa", "Planícies da Polônia", "Enfrente os cavaleiros europeus em Legnica.", "Mantenha Subotai vivo e esmague os inimigos.", CampaignObjectiveType.PROTECT_HERO_AND_CONQUER, 1, "Subotai", "u_cav_hero_subotai", 12065L, 640, 640, 500, 320, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.ARCHER), 3),
                CampaignMissionSpec("cam4", 6, "6. Pax Mongolia", "Rio Sajó (Hungria)", "Atravessa o rio congelado e conquiste a Hungria para selar o Império Mongol.", "Destrua toda a resistência húngara.", CampaignObjectiveType.DESTROY_ALL_ENEMIES, 1, "Subotai", "u_cav_hero_subotai", 12066L, 700, 700, 560, 360, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.ARCHER, EntityKind.ARCHER), 3)
            )
        ),
        ClassicCampaign(
            id = "cam5",
            titlePtBr = "Barbarossa",
            subtitlePtBr = "Sacro Império Romano • Alemanha (1152)",
            iconRelativePath = "widgetui/textures/campaign/campaign_selection/campaign_icons/05_barbarossa_normal.png",
            portraitRelativePath = "widgetui/textures/campaign/cam5/barbarossa.dds",
            backgroundRelativePath = "widgetui/textures/campaign/cam5/barbarossa_background.dds",
            campaignArchivePath = "resources/_common/campaign/cam5.aoe2campaign",
            jsonMetadataPath = "resources/_common/campaign/cam5.json",
            introMoviePath = "resources/br/campaign/movies/cm5.wmv",
            missions = listOf(
                CampaignMissionSpec("cam5", 1, "1. Sacro Imperador Romano", "Ducados Germânicos", "Submeta os príncipes rebeldes e conquiste a coroa imperial.", "Destrua os exércitos rivais dos ducados.", CampaignObjectiveType.DESTROY_ALL_ENEMIES, 1, "Barbarossa", "u_cav_hero_frankish_paladin", 11521L, 450, 450, 340, 260, listOf(EntityKind.SWORDSMAN, EntityKind.SWORDSMAN, EntityKind.CAVALRY), 1, "resources/br/campaign/movies/cm5.wmv"),
                CampaignMissionSpec("cam5", 2, "2. Henrique, o Leão", "Polônia e Baviera", "Mantenha a lealdade de Henrique e derrote os inimigos no leste.", "Proteja Barbarossa e elimine as forças hostis.", CampaignObjectiveType.PROTECT_HERO_AND_CONQUER, 1, "Barbarossa", "u_cav_hero_frankish_paladin", 11522L, 500, 500, 380, 280, listOf(EntityKind.CAVALRY, EntityKind.SWORDSMAN, EntityKind.SWORDSMAN, EntityKind.ARCHER), 2),
                CampaignMissionSpec("cam5", 3, "3. Papa e Antipapa", "Norte da Itália", "Marche sobre Milão e imponha a autoridade do Imperador.", "Construa uma fortificação e derrube a defesa italiana.", CampaignObjectiveType.BUILD_CASTLE_OR_TOWER, 1, "Barbarossa", "u_cav_hero_frankish_paladin", 11523L, 560, 560, 420, 360, listOf(EntityKind.CAVALRY, EntityKind.SWORDSMAN, EntityKind.ARCHER, EntityKind.ARCHER), 2),
                CampaignMissionSpec("cam5", 4, "4. A Liga Lombarda", "Veneza e Pádua", "As cidades italianas formaram uma liga. Fortifique sua posição e contra-ataque.", "Destrua a coalizão inimiga.", CampaignObjectiveType.DESTROY_ALL_ENEMIES, 1, "Barbarossa", "u_cav_hero_frankish_paladin", 11524L, 600, 600, 480, 380, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.SWORDSMAN, EntityKind.ARCHER), 2),
                CampaignMissionSpec("cam5", 5, "5. A Marcha de Barbarossa", "Anatólia", "Conduza a cruzada germânica através da Ásia Menor.", "Mantenha o comandante vivo e abra caminho.", CampaignObjectiveType.PROTECT_HERO_AND_CONQUER, 1, "Barbarossa", "u_cav_hero_frankish_paladin", 11525L, 650, 650, 520, 360, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.SWORDSMAN, EntityKind.SWORDSMAN, EntityKind.ARCHER), 3),
                CampaignMissionSpec("cam5", 6, "6. O Imperador Adormecido", "Jerusalém", "Leve o legado do Imperador até o coração de Jerusalém.", "Destrua todas as forças inimigas para completar a cruzada.", CampaignObjectiveType.DESTROY_ALL_ENEMIES, 1, "Cavaleiro Teutônico", "u_cav_hero_frankish_paladin", 11526L, 720, 720, 580, 420, listOf(EntityKind.CAVALRY, EntityKind.CAVALRY, EntityKind.SWORDSMAN, EntityKind.SWORDSMAN, EntityKind.ARCHER, EntityKind.ARCHER), 3)
            )
        )
    )

    /**
     * Finds official extracted campaign slideshow PNGs (`intro` or `outro`) for a mission.
     */
    fun findSlideshowFrames(
        assetsRootDir: File,
        campaignId: String,
        missionNumber: Int,
        phase: String = "intro"
    ): List<File> {
        val dir = File(assetsRootDir, "widgetui/textures/campaign/$campaignId/$missionNumber/$phase")
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles { f -> f.isFile && f.extension.equals("png", ignoreCase = true) }
            ?.sortedBy { f -> f.nameWithoutExtension.toIntOrNull() ?: Int.MAX_VALUE }
            ?: emptyList()
    }

    /**
     * Parses unencrypted Genie `.aoe2campaign` binary headers (`cam2`..`cam5`) to inspect embedded scenarios.
     */
    fun parseCampaignArchiveHeader(bytes: ByteArray): Aoe2CampaignArchiveHeader? {
        if (bytes.size < 264) return null
        val version = String(bytes, 0, 4, Charsets.US_ASCII)
        if (!version.startsWith("1.") && !version.startsWith("2.")) return null

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val nameEnd = (4 until 260).firstOrNull { bytes[it].toInt() == 0 } ?: 260
        val campaignName = String(bytes, 4, nameEnd - 4, Charsets.UTF_8).trim()
        val count = buf.getInt(260).coerceIn(0, 64)

        val names = ArrayList<String>(count)
        var cursor = 264
        for (i in 0 until count) {
            if (cursor + 8 + 255 + 255 > bytes.size) break
            // size (4), offset (4), scenarioName (255), filename (255)
            cursor += 8
            val sEnd = (cursor until (cursor + 255)).firstOrNull { bytes[it].toInt() == 0 } ?: (cursor + 255)
            val sName = String(bytes, cursor, sEnd - cursor, Charsets.UTF_8).trim()
            if (sName.isNotEmpty()) names.add(sName)
            cursor += 510
        }
        return Aoe2CampaignArchiveHeader(version = version, name = campaignName, scenarioNames = names)
    }

    fun inspectInstalledCampaignArchives(assetsRootDir: File): Map<String, Aoe2CampaignArchiveHeader> {
        val result = LinkedHashMap<String, Aoe2CampaignArchiveHeader>()
        for (cam in classicCampaigns) {
            val file = File(assetsRootDir, cam.campaignArchivePath)
            if (file.isFile && file.name.endsWith(".aoe2campaign", ignoreCase = true)) {
                runCatching {
                    val headerSize = minOf(file.length(), 65536L).toInt()
                    val headerBytes = ByteArray(headerSize)
                    file.inputStream().use { it.read(headerBytes) }
                    parseCampaignArchiveHeader(headerBytes)?.let { result[cam.id] = it }
                }
            }
        }
        return result
    }

    /**
     * Loads only the campaigns present in the user's extracted official pack, hydrating scenario
     * names directly from `.aoe2campaign` archive headers and `cam*.json` metadata when available.
     */
    fun loadInstalledCampaigns(assetsRootDir: File): List<ClassicCampaign> {
        val archiveHeaders = inspectInstalledCampaignArchives(assetsRootDir)
        return classicCampaigns.filter { cam ->
            File(assetsRootDir, cam.jsonMetadataPath).isFile ||
                File(assetsRootDir, cam.campaignArchivePath).isFile
        }.map { cam ->
            val header = archiveHeaders[cam.id]
            if (header == null || header.scenarioNames.isEmpty()) {
                cam
            } else {
                val hydratedMissions = cam.missions.mapIndexed { idx, spec ->
                    val officialName = header.scenarioNames.getOrNull(idx)
                    if (!officialName.isNullOrBlank()) {
                        spec.copy(titlePtBr = "${idx + 1}. $officialName")
                    } else {
                        spec
                    }
                }
                cam.copy(missions = hydratedMissions)
            }
        }
    }
}

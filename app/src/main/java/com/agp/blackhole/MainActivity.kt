package com.agp.blackhole

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.*
import kotlin.random.Random

fun getBlinkAlpha(speed: Double = 300.0, minAlpha: Float = 0.5f, maxAlpha: Float = 1.0f): Float {
    val pulse = (sin(System.currentTimeMillis() / speed) * 0.5 + 0.5).toFloat()
    return minAlpha + (pulse * (maxAlpha - minAlpha))
}

// ==================== SHARED PREFERENCES HELPER ====================
object GamePreferences {
    private const val PREFS_NAME = "blackhole_game_prefs"
    private const val KEY_HIGH_SCORE = "high_score"
    private const val KEY_CURRENT_LEVEL = "current_level"
    private const val KEY_ACCUMULATED_SCORE = "accumulated_score"

    fun saveHighScore(context: Context, score: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_HIGH_SCORE, score).apply()
    }

    fun getHighScore(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_HIGH_SCORE, 0)
    }

    fun saveCurrentLevel(context: Context, level: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_CURRENT_LEVEL, level).apply()
    }

    fun getCurrentLevel(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_CURRENT_LEVEL, 1)
    }

    fun saveAccumulatedScore(context: Context, score: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_ACCUMULATED_SCORE, score).apply()
    }

    fun getAccumulatedScore(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_ACCUMULATED_SCORE, 0)
    }

    fun resetProgress(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_CURRENT_LEVEL, 1)
            .putInt(KEY_ACCUMULATED_SCORE, 0)
            .apply()
    }
}

// ==================== MAIN ACTIVITY ====================
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = LocalDensity.current.density,
                    fontScale = 1f
                )
            ) {
                MaterialTheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = Color(0xFF0a0e27)
                    ) {
                        GameScreen()
                    }
                }
            }
        }
    }
}

// ==================== GAME STATES ====================
enum class GameState {
    MENU,
    PLAYING,
    GAME_OVER,
    LEVEL_COMPLETE,
    LEVEL_SELECT
}

enum class ObjectType(val baseRadius: Float, val points: Int) {
    COIN(8f, 1),
    ROCK(15f, 3),
    TREE(25f, 5),
    CAR(35f, 10),
    BUILDING(50f, 20),
    SPEED_BOOST(12f, 2),
    SHIELD(12f, 2),
    DASH_BOOST(12f, 2)
}

// ==================== DATA CLASSES ====================
data class BlackHole(
    val position: Offset,
    val radius: Float,
    val power: Float,
    val velocity: Offset = Offset.Zero,
    val targetPosition: Offset? = null,
    val isPlayer: Boolean = false,
    val speedMultiplier: Float = 1.0f
)

data class GameObject(
    val id: Int,
    val type: ObjectType,
    val position: Offset,
    val radius: Float = type.baseRadius
)

data class Star(
    val position: Offset,
    val size: Float
)

data class LevelConfig(
    val level: Int,
    val enemyCount: Int,
    val enemyMinPower: Float,
    val enemyMaxPower: Float,
    val playerStartPower: Float = 30f
) {
    companion object {
        fun getConfig(level: Int): LevelConfig {
            val baseEnemyCount = 3
            val enemyCount = baseEnemyCount + (level - 1)

            val baseMinPower = 25f
            val baseMaxPower = 35f
            val powerIncrement = 10f

            val enemyMinPower = baseMinPower + ((level - 1) * powerIncrement)
            val enemyMaxPower = baseMaxPower + ((level - 1) * powerIncrement)

            return LevelConfig(
                level = level,
                enemyCount = enemyCount,
                enemyMinPower = enemyMinPower,
                enemyMaxPower = enemyMaxPower,
                playerStartPower = 30f
            )
        }
    }
}

// ==================== ANIMASI CLASSES ====================
data class AbsorptionAnimation(
    val startPos: Offset,
    val endPos: Offset,
    val startRadius: Float,
    val color: Color,
    val progress: Float = 0f,
    val duration: Int = 15
)

data class GrowthAnimation(
    val position: Offset,
    val targetPower: Float,
    val currentPower: Float,
    val progress: Float = 0f,
    val duration: Int = 10
)

// ==================== GAME ENGINE ====================
data class GameEngine(
    val player: BlackHole = BlackHole(Offset(2000f, 2000f), 30f, 30f, isPlayer = true),
    val objects: List<GameObject> = emptyList(),
    val enemies: List<BlackHole> = emptyList(),
    val stars: List<Star> = emptyList(),
    val score: Int = 0,
    val isGameOver: Boolean = false,
    val worldWidth: Float = 4000f,
    val worldHeight: Float = 4000f,
    val frameCount: Int = 0,
    val screenWidth: Float = 1080f,
    val screenHeight: Float = 2000f,
    val absorptionAnimations: List<AbsorptionAnimation> = emptyList(),
    val growthAnimations: Map<String, GrowthAnimation> = emptyMap(),
    val speedBoostEndFrame: Int = 0,
    val shieldEndFrame: Int = 0,
    val dashBoostEndFrame: Int = 0,
    val dashBoostInventory: Int = 0,  // NEW: Inventory untuk dash boost
    val currentLevel: Int = 1,
    val totalEnemiesKilled: Int = 0,
    val isLevelComplete: Boolean = false
) {

    fun initialize(level: Int, worldW: Float = 3000f, worldH: Float = 3000f, screenW: Float, screenH: Float): GameEngine {
        val levelConfig = LevelConfig.getConfig(level)

        val stars = List(100) {
            Star(
                position = Offset(Random.nextFloat() * worldW, Random.nextFloat() * worldH),
                size = Random.nextFloat() * 2f + 1f
            )
        }

        val objects = mutableListOf<GameObject>()
        var id = 0

        repeat(40) {
            objects.add(GameObject(
                id = id++,
                type = ObjectType.COIN,
                position = Offset(Random.nextFloat() * worldW, Random.nextFloat() * worldH)
            ))
        }
        repeat(15) {
            objects.add(GameObject(
                id = id++,
                type = ObjectType.SPEED_BOOST,
                position = Offset(Random.nextFloat() * worldW, Random.nextFloat() * worldH)
            ))
        }
        repeat(10) {
            objects.add(GameObject(
                id = id++,
                type = ObjectType.SHIELD,
                position = Offset(Random.nextFloat() * worldW, Random.nextFloat() * worldH)
            ))
        }
        repeat(10) {
            objects.add(GameObject(
                id = id++,
                type = ObjectType.DASH_BOOST,
                position = Offset(Random.nextFloat() * worldW, Random.nextFloat() * worldH)
            ))
        }
        repeat(30) {
            objects.add(GameObject(
                id = id++,
                type = ObjectType.ROCK,
                position = Offset(Random.nextFloat() * worldW, Random.nextFloat() * worldH)
            ))
        }
        repeat(20) {
            objects.add(GameObject(
                id = id++,
                type = ObjectType.TREE,
                position = Offset(Random.nextFloat() * worldW, Random.nextFloat() * worldH)
            ))
        }
        repeat(15) {
            objects.add(GameObject(
                id = id++,
                type = ObjectType.CAR,
                position = Offset(Random.nextFloat() * worldW, Random.nextFloat() * worldH)
            ))
        }
        repeat(10) {
            objects.add(GameObject(
                id = id++,
                type = ObjectType.BUILDING,
                position = Offset(Random.nextFloat() * worldW, Random.nextFloat() * worldH)
            ))
        }

        val enemies = List(levelConfig.enemyCount) {
            val angle = (it.toFloat() / levelConfig.enemyCount) * 2 * PI.toFloat()
            val dist = 800f
            val spawnPos = Offset(worldW / 2, worldH / 2) + Offset(cos(angle) * dist, sin(angle) * dist)

            BlackHole(
                position = spawnPos,
                radius = 30f,
                power = Random.nextFloat() * (levelConfig.enemyMaxPower - levelConfig.enemyMinPower) + levelConfig.enemyMinPower,
                velocity = Offset((Random.nextFloat() - 0.5f) * 2f, (Random.nextFloat() - 0.5f) * 2f)
            )
        }

        return copy(
            stars = stars,
            objects = objects,
            enemies = enemies,
            worldWidth = worldW,
            worldHeight = worldH,
            player = player.copy(
                position = Offset(worldW / 2, worldH / 2),
                radius = 30f,
                power = levelConfig.playerStartPower
            ),
            screenWidth = screenW,
            screenHeight = screenH,
            currentLevel = level,
            totalEnemiesKilled = 0,
            isLevelComplete = false,
            score = 0,
            shieldEndFrame = 0,
            dashBoostEndFrame = 0,
            dashBoostInventory = 0
        )
    }

    private fun powerToRadius(power: Float): Float {
        return (30f + (power * 0.7f)).coerceAtMost(100f)
    }

    fun update(): GameEngine {
        var newPlayer = player
        val newObjects = objects.toMutableList()
        val newEnemies = enemies.toMutableList()
        var newScore = score
        var gameOver = isGameOver
        var levelComplete = isLevelComplete
        val newAbsorptionAnimations = mutableListOf<AbsorptionAnimation>()
        val newGrowthAnimations = growthAnimations.toMutableMap()
        val newFrameCount = frameCount + 1

        absorptionAnimations.forEach { anim ->
            if (anim.progress < 1f) {
                newAbsorptionAnimations.add(
                    anim.copy(progress = anim.progress + (1f / anim.duration))
                )
            }
        }

        var shouldMove = false
        var moveDirection = Offset.Zero

        // CHANGED: Dash boost sekarang hanya aktif saat dashBoostEndFrame > frameCount
        val hasDashBoost = newFrameCount < dashBoostEndFrame

        if (newPlayer.targetPosition != null) {
            val dir = (newPlayer.targetPosition - newPlayer.position)
            val dist = sqrt(dir.x * dir.x + dir.y * dir.y)

            if (dist > 15f) {
                moveDirection = Offset(dir.x / dist, dir.y / dist)
                shouldMove = true
            } else {
                newPlayer = newPlayer.copy(targetPosition = null)
            }
        }

        if (!shouldMove) {
            val edibleObjects = newObjects.filter {
                newPlayer.power > it.type.points * 2f
            }

            if (edibleObjects.isNotEmpty()) {
                var nearestFood: GameObject? = null
                var minDist = Float.MAX_VALUE

                for (obj in edibleObjects) {
                    val dx = obj.position.x - newPlayer.position.x
                    val dy = obj.position.y - newPlayer.position.y
                    val dist = sqrt(dx * dx + dy * dy)

                    if (dist < minDist) {
                        minDist = dist
                        nearestFood = obj
                    }
                }

                if (nearestFood != null && minDist < 800f) {
                    val dx = nearestFood.position.x - newPlayer.position.x
                    val dy = nearestFood.position.y - newPlayer.position.y
                    moveDirection = Offset(dx / minDist, dy / minDist)
                    shouldMove = true
                }
            }
        }

        if (shouldMove) {
            val baseSpeed = 5f
            val speedMultiplier = if (newFrameCount < speedBoostEndFrame) 1.8f else 1.0f
            val dashMultiplier = if (hasDashBoost) 4.0f else 1.0f
            val speed = baseSpeed * speedMultiplier * dashMultiplier

            val newX = newPlayer.position.x + moveDirection.x * speed
            val newY = newPlayer.position.y + moveDirection.y * speed

            newPlayer = newPlayer.copy(
                position = Offset(
                    newX.coerceIn(powerToRadius(newPlayer.power), worldWidth - powerToRadius(newPlayer.power)),
                    newY.coerceIn(powerToRadius(newPlayer.power), worldHeight - powerToRadius(newPlayer.power))
                )
            )
        }

        val updatedEnemies = mutableListOf<BlackHole>()

        for ((enemyIndex, enemy) in newEnemies.withIndex()) {
            var targetPos = enemy.position
            var moveSpeed = 2f

            val dxToPlayer = newPlayer.position.x - enemy.position.x
            val dyToPlayer = newPlayer.position.y - enemy.position.y
            val distToPlayer = sqrt(dxToPlayer * dxToPlayer + dyToPlayer * dyToPlayer)

            val canEatPlayer = enemy.power > newPlayer.power * 1.2f
            val shouldFleeFromPlayer = newPlayer.power > enemy.power * 1.2f

            when {
                shouldFleeFromPlayer && distToPlayer < 400f -> {
                    val fleeDir = Offset(-dxToPlayer / distToPlayer, -dyToPlayer / distToPlayer)
                    targetPos = enemy.position + fleeDir * 4f
                    moveSpeed = 4f
                }
                canEatPlayer && distToPlayer < 600f -> {
                    val chaseDir = Offset(dxToPlayer / distToPlayer, dyToPlayer / distToPlayer)
                    targetPos = enemy.position + chaseDir * 3f
                    moveSpeed = 3f
                }
                else -> {
                    val edibleForEnemy = newObjects.filter {
                        enemy.power > it.type.points * 2f
                    }
                    var nearestObject: GameObject? = null
                    var minDist = Float.MAX_VALUE

                    for (obj in edibleForEnemy) {
                        val dx = obj.position.x - enemy.position.x
                        val dy = obj.position.y - enemy.position.y
                        val dist = sqrt(dx * dx + dy * dy)

                        if (dist < minDist) {
                            minDist = dist
                            nearestObject = obj
                        }
                    }

                    if (nearestObject != null && minDist < 400f) {
                        val dx = nearestObject.position.x - enemy.position.x
                        val dy = nearestObject.position.y - enemy.position.y
                        val dir = Offset(dx / minDist, dy / minDist)
                        targetPos = enemy.position + dir * moveSpeed
                    } else {
                        if (frameCount % 60 == 0) {
                            val newVel = Offset(
                                (Random.nextFloat() - 0.5f) * 3f,
                                (Random.nextFloat() - 0.5f) * 3f
                            )
                            updatedEnemies.add(enemy.copy(velocity = newVel, position = targetPos))
                            continue
                        }
                        targetPos = enemy.position + enemy.velocity
                    }
                }
            }

            targetPos = Offset(
                targetPos.x.coerceIn(powerToRadius(enemy.power), worldWidth - powerToRadius(enemy.power)),
                targetPos.y.coerceIn(powerToRadius(enemy.power), worldHeight - powerToRadius(enemy.power))
            )

            updatedEnemies.add(enemy.copy(position = targetPos))
        }

        val objectsToRemove = mutableSetOf<Int>()

        for ((enemyIndex, enemy) in updatedEnemies.withIndex()) {
            for (obj in newObjects) {
                if (objectsToRemove.contains(obj.id)) continue

                val dx = obj.position.x - enemy.position.x
                val dy = obj.position.y - enemy.position.y
                val dist = sqrt(dx * dx + dy * dy)

                if (enemy.power > obj.type.points * 2f && dist < powerToRadius(enemy.power)) {
                    objectsToRemove.add(obj.id)

                    val color = when (obj.type) {
                        ObjectType.COIN -> Color(0xFFffd93d)
                        ObjectType.ROCK -> Color(0xFF95a5a6)
                        ObjectType.TREE -> Color(0xFF27ae60)
                        ObjectType.CAR -> Color(0xFFe74c3c)
                        ObjectType.BUILDING -> Color(0xFF34495e)
                        ObjectType.SPEED_BOOST -> Color(0xFF00d2ff)
                        ObjectType.SHIELD -> Color(0xFFffaa00)
                        ObjectType.DASH_BOOST -> Color(0xFFff00ff)
                    }
                    newAbsorptionAnimations.add(
                        AbsorptionAnimation(
                            startPos = obj.position,
                            endPos = enemy.position,
                            startRadius = obj.radius,
                            color = color
                        )
                    )
                }
            }
        }

        val finalEnemies = updatedEnemies.mapIndexed { index, enemy ->
            val absorbed = newObjects.filter { obj ->
                objectsToRemove.contains(obj.id) &&
                        enemy.power > obj.type.points * 2f &&
                        sqrt((obj.position.x - enemy.position.x).pow(2) + (obj.position.y - enemy.position.y).pow(2)) < powerToRadius(enemy.power)
            }
            if (absorbed.isNotEmpty()) {
                val powerGain = absorbed.sumOf { it.type.points.toDouble() }.toFloat()
                val newPower = enemy.power + powerGain

                newGrowthAnimations["enemy_$index"] = GrowthAnimation(
                    position = enemy.position,
                    targetPower = newPower,
                    currentPower = enemy.power
                )

                enemy.copy(power = newPower)
            } else {
                enemy
            }
        }

        var newSpeedBoostEndFrame = speedBoostEndFrame
        var newShieldEndFrame = shieldEndFrame
        var newDashBoostEndFrame = dashBoostEndFrame
        var newDashBoostInventory = dashBoostInventory

        for (obj in newObjects) {
            if (objectsToRemove.contains(obj.id)) continue

            val dx = obj.position.x - newPlayer.position.x
            val dy = obj.position.y - newPlayer.position.y
            val dist = sqrt(dx * dx + dy * dy)

            if (newPlayer.power > obj.type.points * 2f && dist < powerToRadius(newPlayer.power)) {
                objectsToRemove.add(obj.id)
                newScore += obj.type.points

                if (obj.type == ObjectType.SHIELD) {
                    newShieldEndFrame = newFrameCount + 300
                }

                // CHANGED: Dash boost masuk ke inventory, tidak langsung aktif
                if (obj.type == ObjectType.DASH_BOOST) {
                    newDashBoostInventory += 1
                }

                if (obj.type == ObjectType.SPEED_BOOST) {
                    newSpeedBoostEndFrame = newFrameCount + 180
                }

                val powerGain = obj.type.points.toFloat()
                val newPower = newPlayer.power + powerGain

                val color = when (obj.type) {
                    ObjectType.COIN -> Color(0xFFffd93d)
                    ObjectType.ROCK -> Color(0xFF95a5a6)
                    ObjectType.TREE -> Color(0xFF27ae60)
                    ObjectType.CAR -> Color(0xFFe74c3c)
                    ObjectType.BUILDING -> Color(0xFF34495e)
                    ObjectType.SPEED_BOOST -> Color(0xFF00d2ff)
                    ObjectType.SHIELD -> Color(0xFFffaa00)
                    ObjectType.DASH_BOOST -> Color(0xFFff00ff)
                }
                newAbsorptionAnimations.add(
                    AbsorptionAnimation(
                        startPos = obj.position,
                        endPos = newPlayer.position,
                        startRadius = obj.radius,
                        color = color
                    )
                )

                newGrowthAnimations["player"] = GrowthAnimation(
                    position = newPlayer.position,
                    targetPower = newPower,
                    currentPower = newPlayer.power
                )

                newPlayer = newPlayer.copy(power = newPower)
            }
        }

        newObjects.removeAll { objectsToRemove.contains(it.id) }

        val enemiesToRemove = mutableSetOf<BlackHole>()
        var enemiesKilled = totalEnemiesKilled

        val hasShield = newFrameCount < newShieldEndFrame

        for (enemy in finalEnemies) {
            val dx = newPlayer.position.x - enemy.position.x
            val dy = newPlayer.position.y - enemy.position.y
            val dist = sqrt(dx * dx + dy * dy)

            if (dist < (powerToRadius(newPlayer.power) + powerToRadius(enemy.power)) * 0.7f) {
                if (newPlayer.power > enemy.power * 1.2f) {
                    enemiesToRemove.add(enemy)
                    enemiesKilled++
                    newScore += 50

                    val enemyBonus = enemy.power * 0.3f
                    val newPower = newPlayer.power + enemyBonus

                    newAbsorptionAnimations.add(
                        AbsorptionAnimation(
                            startPos = enemy.position,
                            endPos = newPlayer.position,
                            startRadius = powerToRadius(enemy.power),
                            color = Color(0xFFff6b6b),
                            duration = 20
                        )
                    )

                    newGrowthAnimations["player"] = GrowthAnimation(
                        position = newPlayer.position,
                        targetPower = newPower,
                        currentPower = newPlayer.power,
                        duration = 15
                    )

                    newPlayer = newPlayer.copy(power = newPower)
                } else if (enemy.power > newPlayer.power * 1.2f) {
                    if (!hasShield) {
                        gameOver = true
                    }
                }
            }
        }

        val survivingEnemies = finalEnemies.filter { !enemiesToRemove.contains(it) }.toMutableList()

        val levelConfig = LevelConfig.getConfig(currentLevel)
        if (enemiesKilled >= levelConfig.enemyCount && !levelComplete) {
            levelComplete = true
        }

        val updatedGrowthAnimations = newGrowthAnimations.mapValues { (_, anim) ->
            if (anim.progress < 1f) {
                anim.copy(progress = anim.progress + (1f / anim.duration))
            } else {
                anim
            }
        }.filter { it.value.progress < 1f }

        if (!levelComplete) {
            if (newFrameCount % 180 == 0 && newObjects.size < 100) {
                val type = when (Random.nextInt(100)) {
                    in 0..40 -> ObjectType.COIN
                    in 41..60 -> ObjectType.ROCK
                    in 61..75 -> ObjectType.TREE
                    in 76..85 -> ObjectType.CAR
                    in 86..90 -> ObjectType.BUILDING
                    in 91..95 -> ObjectType.SPEED_BOOST
                    in 96..97 -> ObjectType.SHIELD
                    else -> ObjectType.DASH_BOOST
                }

                val angle = Random.nextFloat() * 2 * PI.toFloat()
                val dist = Random.nextFloat() * 500f + 300f
                val spawnPos = newPlayer.position + Offset(
                    cos(angle) * dist,
                    sin(angle) * dist
                )

                newObjects.add(GameObject(
                    id = newFrameCount + Random.nextInt(10000),
                    type = type,
                    position = Offset(
                        spawnPos.x.coerceIn(50f, worldWidth - 50f),
                        spawnPos.y.coerceIn(50f, worldHeight - 50f)
                    )
                ))
            }
        }

        return copy(
            player = newPlayer,
            objects = newObjects,
            enemies = survivingEnemies,
            score = newScore,
            isGameOver = gameOver,
            frameCount = newFrameCount,
            absorptionAnimations = newAbsorptionAnimations,
            growthAnimations = updatedGrowthAnimations,
            speedBoostEndFrame = newSpeedBoostEndFrame,
            shieldEndFrame = newShieldEndFrame,
            dashBoostEndFrame = newDashBoostEndFrame,
            dashBoostInventory = newDashBoostInventory,
            totalEnemiesKilled = enemiesKilled,
            isLevelComplete = levelComplete
        )
    }

    fun setPlayerTarget(worldX: Float, worldY: Float): GameEngine {
        return copy(player = player.copy(targetPosition = Offset(worldX, worldY)))
    }

    // NEW: Function to activate dash boost
    fun activateDashBoost(): GameEngine {
        return if (dashBoostInventory > 0 && frameCount >= dashBoostEndFrame) {
            copy(
                dashBoostInventory = dashBoostInventory - 1,
                dashBoostEndFrame = frameCount + 180 // 3 seconds
            )
        } else {
            this
        }
    }

    fun getCameraOffset(): Offset {
        val scale = getZoomScale()
        val scaledScreenWidth = screenWidth / scale
        val scaledScreenHeight = screenHeight / scale

        val maxCameraX = (worldWidth - scaledScreenWidth).coerceAtLeast(0f)
        val maxCameraY = (worldHeight - scaledScreenHeight).coerceAtLeast(0f)

        return Offset(
            (player.position.x - scaledScreenWidth / 2).coerceIn(0f, maxCameraX),
            (player.position.y - scaledScreenHeight / 2).coerceIn(0f, maxCameraY)
        )
    }

    fun getZoomScale(): Float {
        val visualRadius = powerToRadius(player.power)
        val targetPlayerScreenSize = min(screenWidth, screenHeight) * 0.15f
        val naturalScale = targetPlayerScreenSize / (visualRadius * 2)

        val minZoomForWorld = maxOf(
            screenWidth / worldWidth,
            screenHeight / worldHeight
        )

        val maxZoomOut = 0.4f
        return naturalScale.coerceIn(minZoomForWorld.coerceAtLeast(maxZoomOut), 1.0f)
    }

    fun getPlayerVisualRadius(): Float = powerToRadius(player.power)
    fun getEnemyVisualRadius(enemy: BlackHole): Float = powerToRadius(enemy.power)
}

// ==================== UI COMPOSABLES ====================
@Composable
fun GameScreen() {
    val context = LocalContext.current

    var gameState by remember { mutableStateOf(GameState.MENU) }
    var score by remember { mutableStateOf(0) }
    var highScore by remember { mutableStateOf(GamePreferences.getHighScore(context)) }
    var currentLevel by remember { mutableStateOf(GamePreferences.getCurrentLevel(context)) }
    var accumulatedScore by remember { mutableStateOf(GamePreferences.getAccumulatedScore(context)) }

    when (gameState) {
        GameState.MENU -> {
            MenuScreen(
                highScore = highScore,
                currentLevel = currentLevel,
                onStartGame = {
                    gameState = GameState.PLAYING
                },
                onContinueGame = {
                    gameState = GameState.PLAYING
                },
                onNewGame = {
                    currentLevel = 1
                    accumulatedScore = 0
                    GamePreferences.resetProgress(context)
                    gameState = GameState.PLAYING
                },
                onLevelSelect = {
                    gameState = GameState.LEVEL_SELECT
                }
            )
        }
        GameState.PLAYING -> {
            GamePlayScreen(
                level = currentLevel,
                onGameOver = { finalScore ->
                    score = accumulatedScore + finalScore
                    if (score > highScore) {
                        highScore = score
                        GamePreferences.saveHighScore(context, score)
                    }
                    gameState = GameState.GAME_OVER
                },
                onLevelComplete = { finalScore ->
                    accumulatedScore += finalScore
                    score = accumulatedScore
                    if (score > highScore) {
                        highScore = score
                        GamePreferences.saveHighScore(context, score)
                    }

                    val newLevel = currentLevel + 1
                    currentLevel = newLevel
                    GamePreferences.saveCurrentLevel(context, newLevel)
                    GamePreferences.saveAccumulatedScore(context, accumulatedScore)

                    gameState = GameState.LEVEL_COMPLETE
                }
            )
        }
        GameState.LEVEL_COMPLETE -> {
            LevelCompleteScreen(
                level = currentLevel,
                score = accumulatedScore,
                onNextLevel = {
                    gameState = GameState.PLAYING
                },
                onMainMenu = {
                    gameState = GameState.MENU
                }
            )
        }
        GameState.GAME_OVER -> {
            GameOverScreen(
                score = score,
                highScore = highScore,
                level = currentLevel,
                onRestart = {
                    gameState = GameState.PLAYING
                },
                onMainMenu = {
                    gameState = GameState.MENU
                }
            )
        }
        GameState.LEVEL_SELECT -> {
            LevelSelectScreen(
                currentUnlockedLevel = currentLevel,
                onLevelSelected = { selectedLevel ->
                    currentLevel = selectedLevel
                    gameState = GameState.PLAYING
                },
                onBackToMenu = {
                    gameState = GameState.MENU
                }
            )
        }
    }
}

@Composable
fun MenuScreen(
    highScore: Int,
    currentLevel: Int,
    onStartGame: () -> Unit,
    onContinueGame: () -> Unit,
    onNewGame: () -> Unit,
    onLevelSelect: () -> Unit
) {
    Image(
        painter = painterResource(id = R.drawable.bg_black_hole),
        contentDescription = "Background",
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop
    )
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {

        Text(
            text = "🌀",
            style = MaterialTheme.typography.displayLarge,
            textAlign = TextAlign.Center,
            color = Color.White
        )
        Text(
            text = "BLACK HOLE",
            style = MaterialTheme.typography.displayLarge,
            textAlign = TextAlign.Center,
            color = Color.White
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "High Score: $highScore",
            style = MaterialTheme.typography.titleMedium,
            color = Color(0xFFaaaaaa)
        )

        if (currentLevel > 1) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Current Progress: Level $currentLevel",
                style = MaterialTheme.typography.titleSmall,
                color = Color(0xFFffd93d)
            )
        }

        Spacer(modifier = Modifier.height(32.dp))

        if (currentLevel > 1) {
            Button(
                onClick = onContinueGame,
                modifier = Modifier
                    .width(200.dp)
                    .height(56.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF00ff00)
                )
            ) {
                Text("CONTINUE", style = MaterialTheme.typography.titleMedium, color = Color.Black)
            }
            Spacer(modifier = Modifier.height(16.dp))

            if (currentLevel >= 2) {
                Button(
                    onClick = onLevelSelect,
                    modifier = Modifier
                        .width(200.dp)
                        .height(56.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFffd93d)
                    )
                ) {
                    Text("SELECT LEVEL", style = MaterialTheme.typography.titleMedium, color = Color.Black)
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }

        Button(
            onClick = if (currentLevel > 1) onNewGame else onStartGame,
            modifier = Modifier
                .width(200.dp)
                .height(56.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF4a4aff)
            )
        ) {
            Text(
                if (currentLevel > 1) "NEW GAME" else "START GAME",
                style = MaterialTheme.typography.titleMedium
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "🎯 Level-Based Missions!",
            style = MaterialTheme.typography.bodyLarge,
            color = Color(0xFFffd93d)
        )
        Text(
            text = "🛡️ Shield • ⚡ Dash • 🚀 Speed",
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF888888)
        )
        Text(
            text = "Power matters, not size!",
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF888888)
        )
    }
}

@Composable
fun LevelSelectScreen(
    currentUnlockedLevel: Int,
    onLevelSelected: (Int) -> Unit,
    onBackToMenu: () -> Unit
) {
    // CHANGED: Show all levels up to current + 10 for infinite scrolling
    val maxDisplayLevel = currentUnlockedLevel + 10
    val levels = (1..maxDisplayLevel).toList()

    Image(
        painter = painterResource(id = R.drawable.bg_black_hole),
        contentDescription = "Background",
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "SELECT LEVEL",
            style = MaterialTheme.typography.displayMedium,
            color = Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 24.dp)
        )

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(levels) { level ->
                val isUnlocked = level <= currentUnlockedLevel
                val levelConfig = LevelConfig.getConfig(level)

                LevelCard(
                    level = level,
                    isUnlocked = isUnlocked,
                    enemyCount = levelConfig.enemyCount,
                    enemyPower = "${levelConfig.enemyMinPower.toInt()}-${levelConfig.enemyMaxPower.toInt()}",
                    onClick = {
                        if (isUnlocked) {
                            onLevelSelected(level)
                        }
                    }
                )
            }
        }

        OutlinedButton(
            onClick = onBackToMenu,
            modifier = Modifier
                .fillMaxWidth(0.8f)
                .height(50.dp)
        ) {
            Text("BACK TO MENU", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
fun LevelCard(
    level: Int,
    isUnlocked: Boolean,
    enemyCount: Int,
    enemyPower: String,
    onClick: () -> Unit
) {
    val cardColor = if (isUnlocked) {
        Color(0xFF4a4aff)
    } else {
        Color(0xFF555555)
    }

    val textColor = if (isUnlocked) Color.White else Color(0xFF888888)

    Card(
        onClick = onClick,
        modifier = Modifier
            .aspectRatio(1f)
            .padding(4.dp),
        colors = CardDefaults.cardColors(
            containerColor = cardColor
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (isUnlocked) 8.dp else 2.dp
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "LEVEL $level",
                style = MaterialTheme.typography.titleSmall,
                color = textColor,
                textAlign = TextAlign.Center
            )

            if (!isUnlocked) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "🔒",
                    style = MaterialTheme.typography.bodyLarge
                )
            } else {
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🎯",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "$enemyCount",
                        style = MaterialTheme.typography.bodySmall,
                        color = textColor,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "⚡",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = enemyPower,
                        style = MaterialTheme.typography.bodySmall,
                        color = textColor,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun GamePlayScreen(
    level: Int,
    onGameOver: (Int) -> Unit,
    onLevelComplete: (Int) -> Unit
) {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current

    val screenWidthPx = with(density) { configuration.screenWidthDp.dp.toPx() }
    val screenHeightPx = with(density) { configuration.screenHeightDp.dp.toPx() }

    var gameEngine by remember(level) {
        mutableStateOf(
            GameEngine().initialize(level, 3000f, 3000f, screenWidthPx, screenHeightPx)
        )
    }
    var isRunning by remember(level) { mutableStateOf(true) }
    var levelCompleteTriggered by remember(level) { mutableStateOf(false) }

    LaunchedEffect(gameEngine.isGameOver, gameEngine.isLevelComplete) {
        if (gameEngine.isGameOver && isRunning) {
            isRunning = false
            delay(500)
            onGameOver(gameEngine.score)
        }

        if (gameEngine.isLevelComplete && !levelCompleteTriggered) {
            levelCompleteTriggered = true
            isRunning = false
            delay(1000)
            onLevelComplete(gameEngine.score)
        }
    }

    LaunchedEffect(isRunning) {
        while (isRunning) {
            gameEngine = gameEngine.update()
            delay(16)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
         Image(
             painter = painterResource(id = R.drawable.bg_blackhole),
             contentDescription = "Background",
             modifier = Modifier.fillMaxSize(),
             contentScale = ContentScale.Crop
         )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val camera = gameEngine.getCameraOffset()
                        val scale = gameEngine.getZoomScale()
                        val worldX = (offset.x / scale) + camera.x
                        val worldY = (offset.y / scale) + camera.y

                        gameEngine = gameEngine.setPlayerTarget(worldX, worldY)
                    }
                }
        ) {
            val camera = gameEngine.getCameraOffset()
            drawGame(gameEngine, camera)
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp)
        ) {
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "🎯 LEVEL ${gameEngine.currentLevel}",
                style = MaterialTheme.typography.titleMedium,
                color = Color(0xFFffd93d)
            )
            Spacer(modifier = Modifier.height(8.dp))

            val levelConfig = LevelConfig.getConfig(gameEngine.currentLevel)
            val remainingEnemies = levelConfig.enemyCount - gameEngine.totalEnemiesKilled

            Text(
                text = "👾 Enemies: ${gameEngine.totalEnemiesKilled}/${levelConfig.enemyCount}",
                style = MaterialTheme.typography.titleMedium,
                color = if (remainingEnemies > 0) Color.White else Color(0xFF00ff00)
            )

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "🏆 Score: ${gameEngine.score}",
                style = MaterialTheme.typography.titleMedium,
                color = Color(0xFFaaaaaa)
            )

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "⚡️ Power: ${String.format("%.0f", gameEngine.player.power)}",
                style = MaterialTheme.typography.titleMedium,
                color = Color(0xFF4a4aff)
            )

            if (gameEngine.player.targetPosition != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "🎯 Moving to target",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF4a4aff)
                )
            } else {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "🤖 Auto-hunting",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF27ae60)
                )
            }

            // NEW: Display active power-ups
            if (gameEngine.frameCount < gameEngine.speedBoostEndFrame) {
                val remainingSeconds = (gameEngine.speedBoostEndFrame - gameEngine.frameCount) / 60
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "🚀 SPEED: ${remainingSeconds}s",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color(0xFF00d2ff)
                )
            }

            if (gameEngine.frameCount < gameEngine.shieldEndFrame) {
                val remainingSeconds = (gameEngine.shieldEndFrame - gameEngine.frameCount) / 60
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "🛡️ SHIELD: ${remainingSeconds}s",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color(0xFFffaa00)
                )
            }

            if (gameEngine.frameCount < gameEngine.dashBoostEndFrame) {
                val remainingSeconds = (gameEngine.dashBoostEndFrame - gameEngine.frameCount) / 60
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "⚡ DASH: ${remainingSeconds}s",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color(0xFFff00ff)
                )
            }

            // Display Dash Boost Inventory
            if (gameEngine.dashBoostInventory > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "⚡ Dash: ${gameEngine.dashBoostInventory}x",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFFff00ff)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            gameEngine = gameEngine.activateDashBoost()
                        },
                        enabled = gameEngine.dashBoostInventory > 0 &&
                                gameEngine.frameCount >= gameEngine.dashBoostEndFrame,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFff00ff),
                            disabledContainerColor = Color(0xFF555555)
                        ),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text(
                            text = "USE ${gameEngine.dashBoostInventory} x",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White
                        )
                    }
                }
            }

            if (gameEngine.isLevelComplete) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "✅ LEVEL COMPLETE!",
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color(0xFF00ff00)
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
        ) {
            MiniMap(
                gameEngine = gameEngine,
                modifier = Modifier.size(120.dp) .padding(top = 25.dp)
            )
        }
    }
}

@Composable
fun MiniMap(
    gameEngine: GameEngine,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val mapSize = size.minDimension
        val worldWidth = gameEngine.worldWidth
        val worldHeight = gameEngine.worldHeight

        // Background
        drawRoundRect(
            color = Color(0xDD000000),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f, 8f),
            size = androidx.compose.ui.geometry.Size(mapSize, mapSize)
        )

        // Border
        drawRoundRect(
            color = Color(0xFF4a4aff),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f, 8f),
            size = androidx.compose.ui.geometry.Size(mapSize, mapSize),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f)
        )

        val scaleX = mapSize / worldWidth
        val scaleY = mapSize / worldHeight
        val scale = minOf(scaleX, scaleY)

        val offsetX = (mapSize - worldWidth * scale) / 2
        val offsetY = (mapSize - worldHeight * scale) / 2

        fun worldToMinimap(worldPos: Offset): Offset {
            return Offset(
                worldPos.x * scale + offsetX,
                worldPos.y * scale + offsetY
            )
        }

        // Draw world boundary
        drawRect(
            color = Color(0xFF2a2e47),
            topLeft = Offset(offsetX, offsetY),
            size = androidx.compose.ui.geometry.Size(worldWidth * scale, worldHeight * scale)
        )

        // Draw enemies
        gameEngine.enemies.forEach { enemy ->
            val miniPos = worldToMinimap(enemy.position)
            val visualRadius = gameEngine.getEnemyVisualRadius(enemy)
            val miniRadius = maxOf(3f, visualRadius * scale * 0.5f)

            val enemyColor = when {
                gameEngine.player.power > enemy.power * 1.2f -> Color(0xFF00ff00) // Player lebih kuat
                enemy.power > gameEngine.player.power * 1.2f -> Color(0xFFff0000) // Enemy lebih kuat
                else -> Color(0xFFffaa00) // Seimbang
            }

            drawCircle(
                color = enemyColor.copy(alpha = 0.3f),
                radius = miniRadius * 1.5f,
                center = miniPos
            )

            drawCircle(
                color = enemyColor,
                radius = miniRadius,
                center = miniPos
            )
        }

        // Draw player
        val playerMiniPos = worldToMinimap(gameEngine.player.position)
        val playerVisualRadius = gameEngine.getPlayerVisualRadius()
        val playerMiniRadius = maxOf(4f, playerVisualRadius * scale * 0.5f)

        drawCircle(
            color = Color(0xFF4a4aff).copy(alpha = 0.5f),
            radius = playerMiniRadius * 2f,
            center = playerMiniPos
        )

        drawCircle(
            color = Color(0xFF4a4aff),
            radius = playerMiniRadius,
            center = playerMiniPos
        )

        drawCircle(
            color = Color.White,
            radius = playerMiniRadius * 0.5f,
            center = playerMiniPos
        )

        // Draw target position
        gameEngine.player.targetPosition?.let { target ->
            val targetMiniPos = worldToMinimap(target)

            drawCircle(
                color = Color(0xFF4a4aff).copy(alpha = 0.6f),
                radius = 4f,
                center = targetMiniPos
            )

            drawLine(
                color = Color(0xFF4a4aff).copy(alpha = 0.4f),
                start = playerMiniPos,
                end = targetMiniPos,
                strokeWidth = 1.5f
            )
        }

        // Legend text
        drawContext.canvas.nativeCanvas.apply {
            val paint = android.graphics.Paint().apply {
                color = android.graphics.Color.WHITE
                textSize = 20f
                textAlign = android.graphics.Paint.Align.CENTER
                isFakeBoldText = true
                setShadowLayer(3f, 0f, 0f, android.graphics.Color.BLACK)
            }
            drawText(
                "MAP",
                mapSize / 2,
                -5f,
                paint
            )
        }
    }
}

@Composable
fun LevelCompleteScreen(
    level: Int,
    score: Int,
    onNextLevel: () -> Unit,
    onMainMenu: () -> Unit
) {
    Image(
        painter = painterResource(id = R.drawable.bg_black_hole),
        contentDescription = "Background",
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop
    )
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "🎉",
            style = MaterialTheme.typography.displayMedium,
            color = Color(0xFFffd93d)
        )
        Text(
            text = "LEVEL $level",
            style = MaterialTheme.typography.displaySmall,
            color = Color(0xFFffd93d)
        )
        Text(
            text = "COMPLETE!",
            style = MaterialTheme.typography.displayMedium,
            color = Color(0xFF00ff00)
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "Score: $score",
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White
        )
        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = "All enemies eliminated!",
            style = MaterialTheme.typography.titleMedium,
            color = Color(0xFFaaaaaa)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Ready for Level ${level + 1}?",
            style = MaterialTheme.typography.titleMedium,
            color = Color(0xFFaaaaaa)
        )

        Spacer(modifier = Modifier.height(32.dp))
        Button(
            onClick = onNextLevel,
            modifier = Modifier
                .width(200.dp)
                .height(56.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF00ff00)
            )
        ) {
            Text("NEXT LEVEL", style = MaterialTheme.typography.titleMedium, color = Color.Black)
        }
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedButton(
            onClick = onMainMenu,
            modifier = Modifier
                .width(200.dp)
                .height(56.dp),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = Color.White
            )
        ) {
            Text("MAIN MENU", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
fun GameOverScreen(
    score: Int,
    highScore: Int,
    level: Int,
    onRestart: () -> Unit,
    onMainMenu: () -> Unit
) {
    Image(
        painter = painterResource(id = R.drawable.bg_black_hole),
        contentDescription = "Background",
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop
    )
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "GAME OVER",
            style = MaterialTheme.typography.displaySmall,
            color = Color(0xFFff6b6b)
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "Level: $level",
            style = MaterialTheme.typography.headlineSmall,
            color = Color(0xFFffd93d)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Score: $score",
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White
        )
        Text(
            text = "High Score: $highScore",
            style = MaterialTheme.typography.titleMedium,
            color = Color(0xFFaaaaaa)
        )
        Spacer(modifier = Modifier.height(32.dp))
        Button(
            onClick = onRestart,
            modifier = Modifier
                .width(200.dp)
                .height(56.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF4a4aff)
            )
        ) {
            Text("PLAY AGAIN", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedButton(
            onClick = onMainMenu,
            modifier = Modifier
                .width(200.dp)
                .height(56.dp),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = Color.White
            )
        ) {
            Text("MAIN MENU", style = MaterialTheme.typography.titleMedium)
        }
    }
}

// ==================== DRAWING FUNCTIONS ====================
fun DrawScope.drawGame(engine: GameEngine, camera: Offset) {
    drawRect(Color.Transparent)

    val zoomScale = engine.getZoomScale()

    scale(zoomScale, zoomScale, Offset.Zero) {
        translate(-camera.x, -camera.y) {
            val extendedWidth = engine.worldWidth + 500f
            val extendedHeight = engine.worldHeight + 500f

            drawRect(
                color = Color.Transparent,
                topLeft = Offset(-250f, -250f),
                size = androidx.compose.ui.geometry.Size(extendedWidth, extendedHeight)
            )

            for (i in -500..engine.worldWidth.toInt() + 500 step 500) {
                drawLine(
                    color = Color.Transparent,
                    start = Offset(i.toFloat(), -250f),
                    end = Offset(i.toFloat(), engine.worldHeight + 250f),
                    strokeWidth = 2f
                )
            }
            for (i in -500..engine.worldHeight.toInt() + 500 step 500) {
                drawLine(
                    color = Color.Transparent,
                    start = Offset(-250f, i.toFloat()),
                    end = Offset(engine.worldWidth + 250f, i.toFloat()),
                    strokeWidth = 2f
                )
            }

            engine.stars.forEach { star ->
                // Setiap bintang berkedip dengan kecepatan berbeda
                val starBlinkAlpha = getBlinkAlpha(
                    speed = 400.0 + (star.size * 100), // Kecepatan berbeda tiap bintang
                    minAlpha = 0.3f,
                    maxAlpha = 0.9f
                )
                drawCircle(
                    color = Color.White,
                    radius = star.size,
                    center = star.position,
                    alpha = starBlinkAlpha
                )
            }

            engine.objects.forEach { obj ->
                drawGameObject(obj, engine.getZoomScale())
            }

            engine.absorptionAnimations.forEach { anim ->
                drawAbsorptionAnimation(anim)
            }

            engine.enemies.forEach { enemy ->
                drawBlackHole(enemy, Color(0xFFff6b6b), engine.player.power)
            }

            drawBlackHole(engine.player, Color(0xFF4a4aff), 0f)

            engine.player.targetPosition?.let { target ->
                drawCircle(
                    color = Color(0xFF4a4aff),
                    radius = 15f,
                    center = target,
                    alpha = 0.7f
                )
                drawCircle(
                    color = Color(0xFF4a4aff),
                    radius = 30f,
                    center = target,
                    alpha = 0.3f
                )

                drawLine(
                    color = Color(0xFF4a4aff),
                    start = engine.player.position,
                    end = target,
                    strokeWidth = 3f,
                    alpha = 0.3f
                )
            }
        }
    }
}

fun DrawScope.drawAbsorptionAnimation(anim: AbsorptionAnimation) {
    val progress = anim.progress.coerceIn(0f, 1f)

    val currentX = anim.startPos.x + (anim.endPos.x - anim.startPos.x) * progress
    val currentY = anim.startPos.y + (anim.endPos.y - anim.startPos.y) * progress
    val currentPos = Offset(currentX, currentY)

    val currentRadius = anim.startRadius * (1f - progress * 0.7f)

    val alpha = (1f - progress * 0.5f).coerceIn(0f, 1f)

    for (i in 1..3) {
        val trailProgress = (progress - i * 0.1f).coerceIn(0f, 1f)
        val trailX = anim.startPos.x + (anim.endPos.x - anim.startPos.x) * trailProgress
        val trailY = anim.startPos.y + (anim.endPos.y - anim.startPos.y) * trailProgress
        val trailPos = Offset(trailX, trailY)
        val trailRadius = anim.startRadius * (1f - trailProgress * 0.8f) * 0.5f
        val trailAlpha = alpha * 0.3f * (1f - i * 0.3f)

        drawCircle(
            color = anim.color,
            radius = trailRadius,
            center = trailPos,
            alpha = trailAlpha
        )
    }

    drawCircle(
        color = anim.color,
        radius = currentRadius,
        center = currentPos,
        alpha = alpha
    )

    drawCircle(
        color = anim.color.copy(alpha = 0.3f),
        radius = currentRadius * 1.5f,
        center = currentPos,
        alpha = alpha * 0.5f
    )
}

fun DrawScope.drawGameObject(obj: GameObject, zoomScale: Float) {
    val color = when (obj.type) {
        ObjectType.COIN -> Color(0xFFffd93d)
        ObjectType.ROCK -> Color(0xFF95a5a6)
        ObjectType.TREE -> Color(0xFF27ae60)
        ObjectType.CAR -> Color(0xFFe74c3c)
        ObjectType.BUILDING -> Color(0xFF34495e)
        ObjectType.SPEED_BOOST -> Color(0xFF00d2ff)
        ObjectType.SHIELD -> Color(0xFFE600FF)
        ObjectType.DASH_BOOST -> Color(0xFFFF0015)
    }

    // SCALING SYSTEM: object akan lebih besar saat zoom out agar tetap terlihat
    val minScreenRadius = when (obj.type) {
        ObjectType.COIN -> 10f          // Coin tetap kecil tapi visible
        ObjectType.ROCK -> 15f          // Rock cukup terlihat
        ObjectType.TREE -> 20f          // Tree lebih besar
        ObjectType.CAR -> 25f           // Car jelas terlihat
        ObjectType.BUILDING -> 35f      // Building paling besar
        ObjectType.SPEED_BOOST -> 18f   // Power-up harus terlihat jelas
        ObjectType.SHIELD -> 18f        // Power-up harus terlihat jelas
        ObjectType.DASH_BOOST -> 18f    // Power-up harus terlihat jelas
    }

    // Radius yang disesuaikan dengan zoom
    // Saat zoom out (zoomScale kecil), radius akan lebih besar
    val adjustedRadius = maxOf(obj.radius, minScreenRadius / zoomScale)

    val blinkAlpha = when (obj.type) {
        ObjectType.COIN -> getBlinkAlpha(speed = 250.0, minAlpha = 0.6f, maxAlpha = 1.0f)
        ObjectType.SPEED_BOOST -> getBlinkAlpha(speed = 150.0, minAlpha = 0.4f, maxAlpha = 1.0f)
        ObjectType.SHIELD -> getBlinkAlpha(speed = 200.0, minAlpha = 0.5f, maxAlpha = 1.0f)
        ObjectType.DASH_BOOST -> getBlinkAlpha(speed = 180.0, minAlpha = 0.5f, maxAlpha = 1.0f)
        else -> getBlinkAlpha(speed = 300.0, minAlpha = 0.7f, maxAlpha = 1.0f)
    }

    drawCircle(
        color = color.copy(alpha = blinkAlpha),
        radius = adjustedRadius,
        center = obj.position
    )

    drawCircle(
        color = color.copy(alpha = blinkAlpha * 0.8f),
        radius = adjustedRadius * 0.7f,
        center = obj.position
    )

    if (obj.type == ObjectType.SPEED_BOOST ||
        obj.type == ObjectType.SHIELD ||
        obj.type == ObjectType.DASH_BOOST) {
        val pulseAlpha = getBlinkAlpha(speed = 100.0, minAlpha = 0.2f, maxAlpha = 0.6f)
        drawCircle(
            color = color.copy(alpha = pulseAlpha),
            radius = adjustedRadius * 2f,
            center = obj.position
        )
    }
}

fun DrawScope.drawBlackHole(hole: BlackHole, accentColor: Color, playerPower: Float) {
    val center = hole.position
    // GUNAKAN RADIUS VISUAL, BUKAN POWER
    val visualRadius = if (hole.isPlayer) {
        // Player: konversi power ke radius visual
        30f + (hole.power * 0.7f).coerceAtMost(70f) // Maksimal 100 (30 + 70)
    } else {
        // Enemy: konversi power ke radius visual
        30f + (hole.power * 0.7f).coerceAtMost(70f) // Maksimal 100 (30 + 70)
    }

    val displayColor = if (!hole.isPlayer && playerPower > 0f) {
        when {
            playerPower > hole.power * 1.2f -> Color(0xFF00ff00) // Player lebih kuat
            hole.power > playerPower * 1.2f -> Color(0xFFff0000) // Enemy lebih kuat
            else -> Color(0xFFffaa00) // Seimbang
        }
    } else {
        accentColor
    }

    // EFEK BLINKING untuk black holes
    val blinkSpeed = if (hole.isPlayer) 200.0 else 250.0
    val blinkAlpha = getBlinkAlpha(speed = blinkSpeed, minAlpha = 0.6f, maxAlpha = 1.0f)

    // Outer rings dengan blinking
    for (i in 3 downTo 1) {
        drawCircle(
            color = displayColor.copy(alpha = blinkAlpha * 0.1f * i),
            radius = visualRadius * (1 + i * 0.3f),
            center = center
        )
    }

    // Outer glow dengan blinking
    drawCircle(
        color = displayColor.copy(alpha = blinkAlpha * 0.3f),
        radius = visualRadius * 1.2f,
        center = center
    )

    // Main black circle (tidak berkedip agar tetap solid)
    drawCircle(
        color = Color.Black,
        radius = visualRadius,
        center = center
    )

    // Accent ring dengan blinking
    drawCircle(
        color = displayColor.copy(alpha = blinkAlpha * 0.8f),
        radius = visualRadius * 0.8f,
        center = center
    )

    // Inner black circle
    drawCircle(
        color = Color.Black,
        radius = visualRadius * 0.5f,
        center = center
    )

    // Core pulse dengan blinking lebih cepat
    val coreBlinkAlpha = getBlinkAlpha(speed = 150.0, minAlpha = 0.3f, maxAlpha = 0.8f)
    drawCircle(
        color = displayColor.copy(alpha = coreBlinkAlpha),
        radius = visualRadius * 0.3f,
        center = center
    )

    // Speed boost effect
    if (hole.isPlayer && hole.speedMultiplier > 1.0f) {
        val speedGlowAlpha = getBlinkAlpha(speed = 100.0, minAlpha = 0.3f, maxAlpha = 0.8f)
        drawCircle(
            color = Color(0xFF00d2ff).copy(alpha = speedGlowAlpha * 0.6f),
            radius = visualRadius * 1.5f,
            center = center
        )
    }

    // Power indicator di tengah black hole (tampilkan POWER, bukan radius)
    // Power text dengan blinking subtle
    val textBlinkAlpha = getBlinkAlpha(speed = 300.0, minAlpha = 0.8f, maxAlpha = 1.0f)
    val powerText = "${hole.power.toInt()}"
    drawContext.canvas.nativeCanvas.apply {
        val paint = android.graphics.Paint().apply {
            color = android.graphics.Color.argb(
                (255 * textBlinkAlpha).toInt(),
                255, 255, 255
            )
            textSize = visualRadius * 0.5f
            textAlign = android.graphics.Paint.Align.CENTER
            isFakeBoldText = true
            setShadowLayer(5f, 0f, 0f, android.graphics.Color.BLACK)
        }
        drawText(
            powerText,
            center.x,
            center.y + (visualRadius * 0.2f),
            paint
        )
    }
}
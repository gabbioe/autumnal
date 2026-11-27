package autumn.simulation

import autumn.flyweight.LeafColorTone
import autumn.flyweight.LeafSizeTier
import autumn.flyweight.LeafVariant

/**
 * Lifecycle stage for an animated leaf particle in the forest simulation.
 */
enum class LeafLifecycleState {
    FALLING,
    LANDED,
}

/**
 * Extrinsic state for an individual animated leaf.
 *
 * Notice this holds no bitmap or pixel array; it stores only spatial, physics,
 * and lifecycle fields alongside the Flyweight key fields ([variant], [colorTone],
 * [rotationStep]) used to look up the shared sprite at render time.
 */
class LeafParticle(
    val id: Long,
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var swayPhase: Float,
    val swaySpeed: Float,
    val swayAmplitude: Float,
    var rotationStep: Int,
    var rotationTimer: Float,
    val rotationInterval: Float,
    val groundY: Float,
    val variant: LeafVariant,
    val colorTone: LeafColorTone,
    val sizeTier: LeafSizeTier = LeafSizeTier.LARGE,
    val sourceTreeBaseY: Int = groundY.toInt(),
    val minLandingX: Float = 0f,
    val maxLandingX: Float = 240f,
    var state: LeafLifecycleState = LeafLifecycleState.FALLING,
    var landedTimeSeconds: Float = 0f,
) {
    /** Tracks the previous sway sign so rotation shifts gently when a leaf reverses direction. */
    var previousSwaySign: Int = 1
}

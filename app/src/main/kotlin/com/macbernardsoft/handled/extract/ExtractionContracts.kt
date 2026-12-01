package com.macbernardsoft.handled.extract

/**
 * Confidence tiers governing Handled's zero-entry autonomy.
 * Step 05 implements ExtractionEngine, RuleBasedExtractor, and OnDeviceModelExtractor here.
 */
enum class AutonomyTier {
    AUTO_CONFIRM,
    PROVISIONAL_ASK,
    IGNORE,
}

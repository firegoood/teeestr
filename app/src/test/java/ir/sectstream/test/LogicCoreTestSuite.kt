package ir.sectstream.test

import kotlin.system.exitProcess

public fun main() {
    val status = runSuites(
        listOf(
            urlPolicyTests,
            contentTypeTests,
            animeIdTests,
            hostAllowlistTests,
            base64Tests,
            miniJsonTests,
            qualityDecoderTests,
            qualityLabelTests,
            contentRangeTests,
            segmentationTests,
            capabilityProbeTests,
            segmentValidationTests,
            validatorResumeTests,
            retryPolicyTests,
            scheduleTests,
            constraintTests,
            watchKeyTests,
            playbackRulesTests,
            autoPlayTests,
            redactionTests,
            textNormalizerTests,
            downloadStateTests,
            urlBuilderTests,
            catalogFiltersTests,
            srcsetTests,
            ratingExtractionTests,
            genreTaxonomyTests,
            modeDerivationTests,
            numberDerivationTests,
            authGateTests,
            contrastTests,
        ),
    )
    exitProcess(status)
}

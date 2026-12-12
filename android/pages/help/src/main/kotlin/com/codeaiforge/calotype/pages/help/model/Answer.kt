// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.help.model

/** One question and its plain answer. */
internal class Answer(val question: String, val answer: String)

/**
 * The answers on screen 43, true of the app as built (each line checked against its source):
 * frame count 3–12 by light (#96, docs/tests/frame-count.md) and the next shot while one develops
 * (ADR-0031); gyro-predicted blur (#100, ADR-0030), sharp-tile merge (#101) and ghost rejection
 * (docs/architecture/pipeline.md); local tone mapping (ADR-0021) and the Ultra HDR gain map
 * (ADR-0034); nothing generated (ADR-0008); Content Credentials (ADR-0010); kept bursts, 7 days by
 * default (ADR-0011); zoom as a crop, grey past 2× (ADR-0025); 108 MP closed to apps
 * (docs/device-notes); no internet permission (ADR-0022, NoNetworkTest). Change them with the app.
 */
internal val ANSWERS =
    listOf(
        Answer(
            "Why does a photo take a few seconds?",
            "Calotype takes up to 12 raw frames and combines 3 to 12 of them: more in dim light. " +
                "You can take the next shot while it finishes."
        ),
        Answer(
            "What happens to the frames?",
            "The gyroscope shows which frames shook; those are left out. The rest are lined up, and each " +
                "part of the photo comes mostly from the frames that are sharp there. Parts that moved come " +
                "from one frame, so nothing doubles."
        ),
        Answer(
            "How are bright and dark parts balanced?",
            "Area by area, so a bright window does not leave the room dark. On HDR screens, highlights that " +
                "had to be toned down can shine brighter again; other screens show the normal photo."
        ),
        Answer(
            "Is anything made up?",
            "No. Calotype only combines, corrects and tones what the camera captured. Nothing is generated, " +
                "filled in or enlarged, and everything happens on your phone."
        ),
        Answer(
            "What is in the photo record?",
            "Every step done to the photo and how many frames were used. It is signed into the photo as " +
                "Content Credentials, so a checker can tell if the file was changed later."
        ),
        Answer(
            "What does “re-develop” mean?",
            "The raw frames are kept for 7 days unless you change it in Settings. When an update develops " +
                "photos differently, Photos offers to develop them again: replace the photo or keep both."
        ),
        Answer(
            "Why is zoom past 2× grey?",
            "Zoom between the lenses is a crop of the photo, never enlarged. Past 2× the crop has much less " +
                "real detail, so the ruler turns grey and the viewfinder says how many megapixels it keeps."
        ),
        Answer(
            "Why not the camera’s full megapixels?",
            "Some phones, like the Redmi Note 14 5G, keep their full-resolution mode (108 MP) for the " +
                "maker’s own camera app. Other apps get 12 MP raw frames, and those are what Calotype combines."
        ),
        Answer(
            "Does anything leave my phone?",
            "No. Calotype has no internet access. Photos leave only when you share them. " +
                "Settings › Privacy & legal lists what is kept."
        )
    )

/** Where to write when the answers are not enough (a role address, not a person's). */
internal const val SUPPORT = "Still stuck? support@codeaiforge.com"

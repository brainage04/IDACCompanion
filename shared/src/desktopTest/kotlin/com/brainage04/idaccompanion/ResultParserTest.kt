package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.scan.OcrLine
import com.brainage04.idaccompanion.scan.ScanDraft
import com.brainage04.idaccompanion.scan.carId
import com.brainage04.idaccompanion.scan.courseId
import com.brainage04.idaccompanion.scan.parseResult
import com.brainage04.idaccompanion.scan.reconcileOcrLines
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResultParserTest {
    private fun parse(vararg lines: String): ScanDraft = parseResult(lines.joinToString("\n"))

    private fun courseIdByName(name: String): Int =
        constJson.course.first { it.name == name }.id

    private fun carIdByName(name: String): Int =
        constJson.car.first { it.name.trim().replace(Regex("\\s+"), " ") == name }.id

    private fun scanCarCode(text: String): String? = Regex("""\(([A-Z0-9-]{2,7})\)""").find(text)?.groupValues?.get(1)

    @Test
    fun officialWinResultScreenParsesItsFields() {
        val lines = listOf(
            "セガ2 E4",
            "YOU WIN!",
            "勝ち残り!",
            "ゴールタイム 3'21\"558",
            "残り時間 18m",
            "走り屋グレード",
            "E5",
            "オンラインランク",
            "勝利 +250",
            "撃破ボーナス +250",
            "獲得合計 +500",
            "D-Console 672",
            "FREE PLAY",
        )
        val draft = parseResult(lines.joinToString("\n"))
        assertEquals("セガ2", draft.driverName)
        assertEquals("E5", draft.grade)
        assertEquals("", draft.courseText)
        assertEquals("", draft.weather)
        assertEquals("", draft.direction)
        assertEquals("", draft.carText)
        assertEquals(201_558, draft.lapTimeMs)
        assertEquals(emptyList<Int>(), draft.sectionSplitsMs)
        assertEquals(lines, draft.rawLines)
    }

    @Test
    fun `lap time accepts quote colon and full-width noise`() {
        val cases = listOf(
            "ゴールタイム 3'21\"558" to 201_558,
            "ゴールタイム 3′21″558" to 201_558,
            "ゴールタイム 3’21”558" to 201_558,
            "ゴールタイム 3:21.558" to 201_558,
            "ゴールタイム ３＇２１＂５５８" to 201_558,
            "ゴールタイム ３：２１．５５８" to 201_558,
            "LAP TIME 2:05.456" to 125_456,
            "TIME: 1:02.003" to 62_003,
            "ゴール\n3'21\"558" to 201_558,
            "3'21\"558" to 201_558,
            "Goal Time 226\"O52" to 146_052,
            "Goal Time 2'26\"052" to 146_052,
            "Goal Time 3'12\"4S8" to 192_458,
        )
        for ((text, expected) in cases) {
            assertEquals(expected, parseResult(text).lapTimeMs, text)
        }
    }

    @Test
    fun `cabinet photo OCR does not turn a truncated time or HUD fraction into a result`() {
        for (text in listOf("Goal Time\n2'26\"052", "oal Time 2’26\"052", "Goal Time  2’26\"052")) {
            val draft = parse("1/2.", text, "セクション1 : 46%", "m3", "Ps")
            assertEquals(146_052, draft.lapTimeMs)
            assertNull(draft.courseId(catalog))
            assertEquals("", draft.grade)
            assertEquals(emptyList(), draft.sectionSplitsMs)
        }
        val cropped = parse("GoaLTime 2’26\"6Té", "Ha B 2", "CREDIT(S) : O")
        assertNull(cropped.lapTimeMs)
        assertEquals("", cropped.grade)
        assertEquals("", cropped.driverName)
        assertEquals(201_558, parse("コールタイィイム 3'21\"558").lapTimeMs)
        val best = parse("BEST TIME 2:15.001", "Goal Time 2:26.052")
        assertEquals(146_052, best.lapTimeMs)
        assertEquals(emptyList(), best.sectionSplitsMs)
    }

    @Test
    fun `invalid or absent times leave the lap time empty`() {
        val texts = listOf("", "   ", "no times here", "1'2", "ゴールタイム 3'60\"000", "ゴールタイム 99:99.999", "3'60\"000")
        for (text in texts) {
            assertNull(parseResult(text).lapTimeMs, text)
        }
    }

    @Test
    fun `section splits are all times other than the lap time in screen order`() {
        val labeled = parse(
            "セクションタイム",
            "1'02\"123",
            "2'03\"456",
            "ゴールタイム 3'21\"558",
        )
        assertEquals(201_558, labeled.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), labeled.sectionSplitsMs)

        val inline = parseResult("1'02\"123 2'03\"456 3'21\"558")
        assertEquals(201_558, inline.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), inline.sectionSplitsMs)

        val fullWidth = parse(
            "セクション",
            "１′０２″１２３",
            "ゴールタイム ３′２１″５５８",
        )
        assertEquals(201_558, fullWidth.lapTimeMs)
        assertEquals(listOf(62_123), fullWidth.sectionSplitsMs)

        val noSplits = parseResult("ゴールタイム 3'21\"558")
        assertEquals(emptyList<Int>(), noSplits.sectionSplitsMs)

        val missingGoal = parse(
            "セクションタイム",
            "1'02\"123",
            "2'03\"456",
        )
        assertNull(missingGoal.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), missingGoal.sectionSplitsMs)

        val croppedGoal = parse(
            "セクションタイム",
            "1'02\"123",
            "2'03\"456",
            "ゴールタイム 3'21\"6Té",
        )
        assertNull(croppedGoal.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), croppedGoal.sectionSplitsMs)

        val oneLineMissingGoal = parse(
            "セクションタイム",
            "1'02\"123 2'03\"456",
        )
        assertNull(oneLineMissingGoal.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), oneLineMissingGoal.sectionSplitsMs)

        val oneLineCroppedGoal = parse(
            "セクションタイム",
            "1'02\"123 2'03\"456",
            "ゴールタイム 3'21\"6Té",
        )
        assertNull(oneLineCroppedGoal.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), oneLineCroppedGoal.sectionSplitsMs)

        val headingWithSplit = parse(
            "セクションタイム 1'02\"123",
            "2'03\"456",
        )
        assertNull(headingWithSplit.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), headingWithSplit.sectionSplitsMs)

        val headingWithSplitCropped = parse(
            "セクションタイム 1'02\"123",
            "2'03\"456",
            "ゴールタイム 3'21\"6Té",
        )
        assertNull(headingWithSplitCropped.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), headingWithSplitCropped.sectionSplitsMs)

        val withGap = parse(
            "セクションタイム",
            "1'02\"123",
            "GAP 0'01\"234",
            "ゴールタイム 3'21\"558",
        )
        assertEquals(201_558, withGap.lapTimeMs)
        assertEquals(listOf(62_123), withGap.sectionSplitsMs)

        val withRecord = parse(
            "セクションタイム",
            "1'02\"123",
            "RECORD 3'05\"045",
            "ゴールタイム 3'21\"558",
        )
        assertEquals(201_558, withRecord.lapTimeMs)
        assertEquals(listOf(62_123), withRecord.sectionSplitsMs)

        val numberedMissing = parse(
            "SECTION1 1'02\"123",
            "SECTION2 2'03\"456",
        )
        assertNull(numberedMissing.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), numberedMissing.sectionSplitsMs)

        val numberedCropped = parse(
            "SECTION1 1'02\"123",
            "SPLIT2 2'03\"456",
            "ゴールタイム 3'21\"6Té",
        )
        assertNull(numberedCropped.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), numberedCropped.sectionSplitsMs)
    }

    @Test
    fun `overlapping dual recognizer readings collapse to one finish time`() {
        val primary = listOf(OcrLine("Goal Time 226\"O52", 0, 0, 200, 20))
        val secondary = listOf(
            OcrLine("Goal Time 2'26\"052", 2, 1, 198, 19),
            OcrLine("セクション", 0, 40, 100, 60),
        )
        val lines = reconcileOcrLines(primary, secondary)
        assertEquals(listOf("Goal Time 2'26\"052", "セクション"), lines)
        val draft = parse(*lines.toTypedArray())
        assertEquals(146_052, draft.lapTimeMs)
        assertEquals(emptyList(), draft.sectionSplitsMs)

        val onlyJapaneseValid = reconcileOcrLines(
            listOf(OcrLine("3'21\"6Té", 0, 0, 200, 20)),
            listOf(OcrLine("ゴールタイム 3'21\"558", 1, 1, 199, 19)),
        )
        assertEquals(listOf("ゴールタイム 3'21\"558"), onlyJapaneseValid)
        assertEquals(201_558, parse(*onlyJapaneseValid.toTypedArray()).lapTimeMs)

        val japaneseSectionLabels = reconcileOcrLines(
            listOf(
                OcrLine("1'02\"123", 0, 40, 200, 60),
                OcrLine("2'03\"456", 0, 70, 200, 90),
            ),
            listOf(
                OcrLine("セクション1 1'02\"123", 0, 40, 260, 60),
                OcrLine("セクション2 2'03\"456", 0, 70, 260, 90),
                OcrLine("ゴールタイム 3'21\"6Té", 0, 100, 260, 120),
            ),
        )
        val sectioned = parse(*japaneseSectionLabels.toTypedArray())
        assertNull(sectioned.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), sectioned.sectionSplitsMs)

        val spanning = reconcileOcrLines(
            listOf(
                OcrLine("1'02\"123", 0, 0, 100, 20),
                OcrLine("2'03\"456", 110, 0, 210, 20),
            ),
            listOf(OcrLine("1'02\"123 2'03\"456", 0, 0, 210, 20)),
        )
        assertEquals(listOf("1'02\"123", "2'03\"456"), spanning)
        val spanningParsed = parse(*spanning.toTypedArray(), "ゴールタイム 3'21\"558")
        assertEquals(201_558, spanningParsed.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), spanningParsed.sectionSplitsMs)

        val complementary = reconcileOcrLines(
            listOf(OcrLine("1'02\"123", 0, 0, 200, 20)),
            listOf(OcrLine("セクション1 1'02\"1Té", 0, 0, 260, 20)),
        )
        assertEquals(listOf("セクション 1'02\"123"), complementary)
        val complementaryParsed = parse(*complementary.toTypedArray(), "ゴールタイム 3'21\"6Té")
        assertNull(complementaryParsed.lapTimeMs)
        assertEquals(listOf(62_123), complementaryParsed.sectionSplitsMs)

        val partialChild = reconcileOcrLines(
            listOf(
                OcrLine("1'02\"123", 0, 0, 100, 20),
                OcrLine("2'03\"4Té", 110, 0, 210, 20),
            ),
            listOf(OcrLine("1'02\"123 2'03\"456", 0, 0, 210, 20)),
        )
        assertEquals(listOf("1'02\"123 2'03\"456"), partialChild)
        val partialParsed = parse(*partialChild.toTypedArray(), "ゴールタイム 3'21\"558")
        assertEquals(201_558, partialParsed.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), partialParsed.sectionSplitsMs)

        val completeCourse = reconcileOcrLines(
            listOf(OcrLine("秋名／下り", 0, 0, 200, 20)),
            listOf(
                OcrLine("秋名", 0, 0, 90, 20),
                OcrLine("／下り", 100, 0, 200, 20),
            ),
        )
        assertEquals(listOf("秋名／下り"), completeCourse)
        val courseDraft = parse(*completeCourse.toTypedArray(), "ゴールタイム 3'21\"558")
        assertEquals(courseIdByName("秋名／下り"), courseDraft.courseId(catalog))

        val mixedCourse = reconcileOcrLines(
            listOf(OcrLine("秋名／下り 3'21\"558", 0, 0, 200, 20)),
            listOf(
                OcrLine("秋名", 0, 0, 90, 20),
                OcrLine("／下り 3'21\"558", 100, 0, 200, 20),
            ),
        )
        assertEquals(listOf("秋名／下り 3'21\"558"), mixedCourse)
        val mixedDraft = parse(*mixedCourse.toTypedArray())
        assertEquals(courseIdByName("秋名／下り"), mixedDraft.courseId(catalog))
        assertEquals(201_558, mixedDraft.lapTimeMs)

        val labelledFields = reconcileOcrLines(
            listOf(
                OcrLine("DRIVER: TAKUMI", 0, 0, 140, 20),
                OcrLine("GRADE: B6", 150, 0, 260, 20),
            ),
            listOf(OcrLine("DRIVER: TAKUMI GRADE: B6", 0, 0, 260, 20)),
        )
        assertEquals(listOf("DRIVER: TAKUMI", "GRADE: B6"), labelledFields)
        val fieldDraft = parse(*labelledFields.toTypedArray())
        assertEquals("TAKUMI", fieldDraft.driverName)
        assertEquals("B6", fieldDraft.grade)

        val snowCourse = reconcileOcrLines(
            listOf(OcrLine("秋名（雪）／下り", 0, 0, 220, 20)),
            listOf(
                OcrLine("秋名（雪）", 0, 0, 110, 20),
                OcrLine("／下り", 120, 0, 220, 20),
            ),
        )
        assertEquals(listOf("秋名（雪）／下り"), snowCourse)
        assertEquals(courseIdByName("秋名（雪）／下り"), parse(*snowCourse.toTypedArray()).courseId(catalog))

        val labelledSplits = reconcileOcrLines(
            listOf(
                OcrLine("セクション1 1'02\"123", 0, 0, 200, 20),
                OcrLine("セクション2 2'03\"456", 0, 30, 200, 50),
            ),
            listOf(OcrLine("1'02\"123 2'03\"456", 0, 0, 200, 50)),
        )
        assertEquals(listOf("セクション1 1'02\"123", "セクション2 2'03\"456"), labelledSplits)
        val labelledDraft = parse(*labelledSplits.toTypedArray(), "ゴールタイム 3'21\"6Té")
        assertNull(labelledDraft.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), labelledDraft.sectionSplitsMs)

        val snowWithTime = reconcileOcrLines(
            listOf(OcrLine("秋名（雪）／下り 3'21\"558", 0, 0, 240, 20)),
            listOf(
                OcrLine("秋名（雪）", 0, 0, 120, 20),
                OcrLine("／下り 3'21\"558", 130, 0, 240, 20),
            ),
        )
        assertEquals(listOf("秋名（雪）／下り 3'21\"558"), snowWithTime)
        val snowWithTimeDraft = parse(*snowWithTime.toTypedArray())
        assertEquals(courseIdByName("秋名（雪）／下り"), snowWithTimeDraft.courseId(catalog))
        assertEquals(201_558, snowWithTimeDraft.lapTimeMs)

        val standaloneWeather = reconcileOcrLines(
            listOf(
                OcrLine("雪", 0, 0, 60, 20),
                OcrLine("秋名／下り", 70, 0, 220, 20),
            ),
            listOf(OcrLine("雪 秋名／下り", 0, 0, 220, 20)),
        )
        assertEquals(listOf("雪", "秋名／下り"), standaloneWeather)
        assertEquals(courseIdByName("秋名（雪）／下り"), parse(*standaloneWeather.toTypedArray()).courseId(catalog))

        val headingAndBareTime = reconcileOcrLines(
            listOf(
                OcrLine("セクションタイム 1'02\"123", 0, 0, 220, 20),
                OcrLine("2'03\"456", 0, 30, 120, 50),
            ),
            listOf(OcrLine("セクションタイム 1'02\"123 2'03\"4Té", 0, 0, 220, 50)),
        )
        assertEquals(listOf("セクションタイム 1'02\"123", "セクション 2'03\"456"), headingAndBareTime)
        val headingDraft = parse(*headingAndBareTime.toTypedArray(), "ゴールタイム 3'21\"6Té")
        assertNull(headingDraft.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), headingDraft.sectionSplitsMs)

        val bareThenLabelled = reconcileOcrLines(
            listOf(
                OcrLine("1'02\"123", 0, 0, 120, 20),
                OcrLine("セクション2 2'03\"456", 0, 30, 200, 50),
            ),
            listOf(OcrLine("セクションタイム 1'02\"123 2'03\"456", 0, 0, 220, 50)),
        )
        val bareThenDraft = parse(*bareThenLabelled.toTypedArray(), "ゴールタイム 3'21\"6Té")
        assertNull(bareThenDraft.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), bareThenDraft.sectionSplitsMs)

        val snowyUsui = reconcileOcrLines(
            listOf(
                OcrLine("Snow", 0, 0, 70, 20),
                OcrLine("Usui – Right loop", 80, 0, 240, 20),
            ),
            listOf(OcrLine("Snow Usui – Right loop", 0, 0, 240, 20)),
        )
        assertEquals(listOf("Snow", "Usui – Right loop"), snowyUsui)
        assertEquals(courseIdByName("碓氷（雪）／右周り"), parse(*snowyUsui.toTypedArray()).courseId(catalog))

        val splitThenFinish = reconcileOcrLines(
            listOf(
                OcrLine("1'02\"123", 0, 0, 120, 20),
                OcrLine("Goal Time 3'21\"558", 0, 30, 220, 50),
            ),
            listOf(OcrLine("1'02\"123 3'21\"558", 0, 0, 220, 50)),
        )
        val splitThenDraft = parse("セクションタイム", *splitThenFinish.toTypedArray())
        assertEquals(201_558, splitThenDraft.lapTimeMs)
        assertEquals(listOf(62_123), splitThenDraft.sectionSplitsMs)

        val bestThenGoal = reconcileOcrLines(
            listOf(
                OcrLine("2:15.001", 0, 0, 100, 20),
                OcrLine("Goal Time 2:26.052", 0, 30, 220, 50),
            ),
            listOf(OcrLine("BEST TIME 2:15.001 2:26.052", 0, 0, 220, 50)),
        )
        val bestThenGoalDraft = parse(*bestThenGoal.toTypedArray())
        assertEquals(146_052, bestThenGoalDraft.lapTimeMs)
        assertEquals(emptyList<Int>(), bestThenGoalDraft.sectionSplitsMs)

        val finishThenBest = reconcileOcrLines(
            listOf(
                OcrLine("2:26.052", 0, 0, 100, 20),
                OcrLine("BEST TIME 2:15.001", 0, 30, 220, 50),
            ),
            listOf(OcrLine("2:26.052 BEST TIME 2:15.001", 0, 0, 220, 50)),
        )
        val finishThenBestDraft = parse(*finishThenBest.toTypedArray())
        assertEquals(146_052, finishThenBestDraft.lapTimeMs)
        assertEquals(emptyList<Int>(), finishThenBestDraft.sectionSplitsMs)

        for (text in listOf(
            "Goal Time 2:26.052 BEST TIME 2:15.001",
            "BEST TIME 2:15.001 Goal Time 2:26.052",
            "2:26.052 BEST TIME 2:15.001",
        )) {
            val combined = parseResult(text)
            assertEquals(146_052, combined.lapTimeMs, text)
            assertEquals(emptyList<Int>(), combined.sectionSplitsMs, text)
        }

        val headingAboveLatin = reconcileOcrLines(
            listOf(
                OcrLine("1'02\"123", 0, 40, 120, 60),
                OcrLine("2'03\"456", 0, 70, 120, 90),
            ),
            listOf(OcrLine("セクションタイム", 0, 10, 200, 30)),
        )
        assertEquals(listOf("セクションタイム", "1'02\"123", "2'03\"456"), headingAboveLatin)
        val orderedDraft = parse(*headingAboveLatin.toTypedArray(), "ゴールタイム 3'21\"6Té")
        assertNull(orderedDraft.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), orderedDraft.sectionSplitsMs)

        for (text in listOf(
            "BEST TIME\n2:15.001\nGoal Time 2:26.052",
            "ベストタイム\n2:15.001\nゴールタイム 2:26.052",
        )) {
            val bestLabelLine = parseResult(text)
            assertEquals(146_052, bestLabelLine.lapTimeMs, text)
            assertTrue(bestLabelLine.sectionSplitsMs.isEmpty(), text)
        }
        for (text in listOf(
            "BEST LAP TIME 2:15.001",
            "BEST LAP TIME 2:15.001\nGoal Time 2'26\"6Té",
        )) {
            val bestLap = parseResult(text)
            assertNull(bestLap.lapTimeMs, text)
            assertTrue(bestLap.sectionSplitsMs.isEmpty(), text)
        }
        for (text in listOf(
            "BEST LAP TIME 2:15.001\nGoal Time 2:26.052",
            "BEST LAP TIME 2:15.001 Goal Time 2:26.052",
        )) {
            val bestLap = parseResult(text)
            assertEquals(146_052, bestLap.lapTimeMs, text)
            assertTrue(bestLap.sectionSplitsMs.isEmpty(), text)
        }
        val combinedFields = parseResult("DRIVER: TAKUMI GRADE: B6")
        assertEquals("TAKUMI", combinedFields.driverName)
        assertEquals("B6", combinedFields.grade)
        val japaneseFields = parseResult("ドライバー: タカシ 走り屋グレード: E5")
        assertEquals("タカシ", japaneseFields.driverName)
        assertEquals("E5", japaneseFields.grade)

        for (text in listOf(
            "BEST LAP TIME\n2:15.001\nGoal Time 2:26.052",
            "BEST LAP TIME 2:15.001\nGoal Time 2:26.052",
        )) {
            val headingBest = parseResult(text)
            assertEquals(146_052, headingBest.lapTimeMs, text)
            assertTrue(headingBest.sectionSplitsMs.isEmpty(), text)
        }
        for (text in listOf("BEST LAP TIME\n2:15.001", "BEST LAP TIME\n2:15.001\nGoal Time 2'26\"6Té")) {
            val headingBest = parseResult(text)
            assertNull(headingBest.lapTimeMs, text)
            assertTrue(headingBest.sectionSplitsMs.isEmpty(), text)
        }
        for (text in listOf("GAP +0:01.234 2:26.052", "Goal Time 2:26.052 GAP +0:01.234")) {
            val signedLabel = parseResult(text)
            assertEquals(146_052, signedLabel.lapTimeMs, text)
            assertTrue(signedLabel.sectionSplitsMs.isEmpty(), text)
        }
        for (spanningText in listOf("BEST TIME 2:26.052 Goal Time 2:26.052", "Goal Time 2:26.052 BEST TIME 2:26.052")) {
            val equalLines = reconcileOcrLines(
                listOf(OcrLine("2:26.052", 0, 0, 100, 20), OcrLine("2:26.052", 0, 30, 100, 50)),
                listOf(OcrLine(spanningText, 0, 0, 260, 50)),
            )
            val equalDraft = parse(*equalLines.toTypedArray())
            assertEquals(146_052, equalDraft.lapTimeMs, spanningText)
            assertTrue(equalDraft.sectionSplitsMs.isEmpty(), spanningText)
        }

        val missingDriver = parseResult("DRIVER:\nGRADE: E5\nYOU WIN!")
        assertEquals("", missingDriver.driverName)
        assertEquals("E5", missingDriver.grade)
        val missingCar = parseResult("CAR:\nCOURSE: 秋名／下り\nYOU WIN!")
        assertEquals("秋名/下り", missingCar.courseText)
        assertEquals("", missingCar.carText)
        val missingCourse = parseResult("COURSE:\nCAR: SPRINTER TRUENO GT-APEX (AE86)\nUNRELATED")
        assertEquals("", missingCourse.courseText)
        assertTrue(missingCourse.carText.contains("AE86"))

        for ((text, expected) in listOf(
            "BEST TIME\n2:15.001 +0:01.234\nGoal Time 2:26.052" to 146_052,
            "BEST TIME\n2:15.001 +0:01.234\nGoal Time 2'26\"6Té" to null,
        )) {
            val headingGap = parseResult(text)
            assertEquals(expected, headingGap.lapTimeMs, text)
            assertTrue(headingGap.sectionSplitsMs.isEmpty(), text)
        }
        for ((primary, secondary) in listOf(
            listOf(OcrLine("BEST LAP TIME 2:15.00?", 0, 0, 220, 20)) to listOf(OcrLine("2:15.001", 0, 0, 100, 20)),
            listOf(OcrLine("2:15.001", 0, 0, 100, 20)) to listOf(OcrLine("BEST LAP TIME 2:15.00?", 0, 0, 220, 20)),
        )) {
            val damagedCompare = reconcileOcrLines(primary, secondary)
            val damagedDraft = parse(*damagedCompare.toTypedArray(), "Goal Time 2:26.052")
            assertEquals(146_052, damagedDraft.lapTimeMs)
            assertTrue(damagedDraft.sectionSplitsMs.isEmpty())
        }
        val labelledCourseAndTime = parseResult("COURSE: 秋名／下り 3'21\"558")
        assertEquals(courseIdByName("秋名／下り"), labelledCourseAndTime.courseId(catalog))
        assertEquals(201_558, labelledCourseAndTime.lapTimeMs)

        for (car in catalog.entries.filter { it.kind == com.brainage04.idaccompanion.catalog.EntryKind.Car }) {
            val parsedCar = parseResult(car.title, catalog)
            assertEquals(car.id, parsedCar.carId(catalog), car.title)
        }
        assertEquals("EG6", parseResult("TIME\n2:26.052\nEG6", catalog).carText)
        assertNotNull(parseResult("TIME\n2:26.052\nEG6", catalog).carId(catalog))
        assertEquals("S13", parseResult("TIME\n2:26.052\nS13", catalog).carText)
        assertEquals("", parseResult("セガ2 EG6", catalog).grade)
        assertEquals("SS5", parseResult("走り屋グレード SS5", catalog).grade)
    val damagedCombined = parseResult("BEST TIME 2:15.00? Goal Time 2:26.052")
    assertEquals(146_052, damagedCombined.lapTimeMs)
    assertTrue(damagedCombined.sectionSplitsMs.isEmpty())
    val labelledCodeDriver = parseResult("DRIVER: EG6\nGRADE: E5", catalog)
    assertEquals("EG6", labelledCodeDriver.driverName)
    assertEquals("E5", labelledCodeDriver.grade)
    val gradeNamedDriver = parseResult("DRIVER: B6")
    assertEquals("B6", gradeNamedDriver.driverName)
    assertEquals("", gradeNamedDriver.grade)
    val driverWithBadge = parseResult("DRIVER: TAKUMI B6")
    assertEquals("TAKUMI", driverWithBadge.driverName)
    assertEquals("B6", driverWithBadge.grade)
    for (text in listOf(
        "1'02\"123 2'03\"456\nGoal Time 3'21\"6Té",
        "1'02\"123 2'03\"456 Goal Time 3'21\"6Té",
    )) {
        val croppedAfterSplits = parseResult(text)
        assertNull(croppedAfterSplits.lapTimeMs, text)
        assertEquals(listOf(62_123, 123_456), croppedAfterSplits.sectionSplitsMs, text)
    }
    for (text in listOf(
        "Goal Time 2'26\"6Té\n1'02\"123",
        "1'02\"123\nGoal Time 2'26\"6Té",
    )) {
        val croppedThenSplit = parseResult(text)
        assertNull(croppedThenSplit.lapTimeMs, text)
        assertEquals(listOf(62_123), croppedThenSplit.sectionSplitsMs, text)
    }
    for (text in listOf(
        "Goal Time\n2:26.052 +0:01.234",
        "ゴールタイム\n2'26\"052 +0:01.234",
    )) {
        val headingWithGap = parseResult(text)
        assertEquals(146_052, headingWithGap.lapTimeMs, text)
        assertTrue(headingWithGap.sectionSplitsMs.isEmpty(), text)
    }
    val mergedCropped = parseResult("Goal Time 2'26\"6Té 1'02\"123")
    assertNull(mergedCropped.lapTimeMs)
    assertEquals(listOf(62_123), mergedCropped.sectionSplitsMs)
    for (text in listOf(
        "Goal Time 226\"6Té 1'02\"123",
        "TIME: 2'26\"6Té 1'02\"123",
        "タイム: 2'26\"6Té 1'02\"123",
        "Goal Time 226\"\n1'02\"123",
        "Goal Time\n2'26\"6Té 1'02\"123",
        "ゴールタイム\n2'26\"6Té 1'02\"123",
        "GoalTime2'26\"6Té\n1'02\"123",
        "GoalTime2'26\"6Té 1'02\"123",
    )) {
        val croppedLabel = parseResult(text)
        assertNull(croppedLabel.lapTimeMs, text)
        assertEquals(listOf(62_123), croppedLabel.sectionSplitsMs, text)
    }
    val spanningFinish = reconcileOcrLines(
        listOf(OcrLine("3'21\"558", 0, 0, 120, 20), OcrLine("1'02\"123", 0, 30, 120, 50)),
        listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 50)),
    )
    val spanningFinishDraft = parse(*spanningFinish.toTypedArray())
    assertEquals(201_558, spanningFinishDraft.lapTimeMs)
    assertEquals(listOf(62_123), spanningFinishDraft.sectionSplitsMs)
        val finishThenSection = parseResult("Goal Time\n3:21.558 SECTION1 1:02.123")
        assertEquals(201_558, finishThenSection.lapTimeMs)
        assertEquals(listOf(62_123), finishThenSection.sectionSplitsMs)
        val inlineSectionTwoSplits = parseResult("セクションタイム 1'02\"123 2'03\"456")
        assertNull(inlineSectionTwoSplits.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), inlineSectionTwoSplits.sectionSplitsMs)
        val inlineSectionNextLine = parseResult("SECTION 1'02\"123 2'03\"456\n3'04\"789")
        assertNull(inlineSectionNextLine.lapTimeMs)
        assertEquals(listOf(62_123, 123_456, 184_789), inlineSectionNextLine.sectionSplitsMs)
    for (finishLabel in listOf("Goal Time", "TIME", "タイム")) {
        for ((primary, secondary) in listOf(
            listOf(OcrLine("3'21\"556", 0, 0, 120, 20), OcrLine("1'02\"123", 0, 30, 120, 50)) to
                listOf(OcrLine("$finishLabel 3'21\"558", 0, 0, 200, 50)),
            listOf(OcrLine("$finishLabel 3'21\"558", 0, 0, 200, 50)) to
                listOf(OcrLine("3'21\"556", 0, 0, 120, 20), OcrLine("1'02\"123", 0, 30, 120, 50)),
        )) {
            val agreed = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
            assertEquals(201_558, agreed.lapTimeMs, finishLabel)
            assertEquals(listOf(62_123), agreed.sectionSplitsMs, finishLabel)
        }
    }
    val spanningCropped = "Goal Time 2'26\"6Té 1'02\"123 2'03\"456"
    for ((primary, secondary) in listOf(
        listOf(OcrLine("1'02\"123", 0, 0, 120, 20), OcrLine("2'03\"456", 0, 30, 120, 50)) to
            listOf(OcrLine(spanningCropped, 0, 0, 300, 50)),
        listOf(OcrLine(spanningCropped, 0, 0, 300, 50)) to
            listOf(OcrLine("1'02\"123", 0, 0, 120, 20), OcrLine("2'03\"456", 0, 30, 120, 50)),
    )) {
        val reconciled = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
        assertNull(reconciled.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), reconciled.sectionSplitsMs)
    }
    val separatedCourse = parseResult("COURSE:\n秋名／下り 3'21\"558", catalog)
    assertEquals("秋名/下り", separatedCourse.courseText)
    assertNotNull(separatedCourse.courseId(catalog))
    assertEquals(201_558, separatedCourse.lapTimeMs)
    val separatedCar = parseResult("CAR:\nIMPREZA WRX STI (GDBF) 3:21.558", catalog)
    assertNotNull(separatedCar.carId(catalog))
    assertEquals(201_558, separatedCar.lapTimeMs)
    val compactReconciled = reconcileOcrLines(
        listOf(OcrLine("Goal Time 226\"6Té 1'02\"123", 0, 0, 300, 20)),
        listOf(OcrLine("1'02\"123", 180, 0, 300, 20)),
    )
    val compactDraft = parse(*compactReconciled.toTypedArray())
    assertNull(compactDraft.lapTimeMs)
    assertEquals(listOf(62_123), compactDraft.sectionSplitsMs)
    val carWithTime = parseResult("CAR: IMPREZA WRX STI (GDBF) 3:21.558", catalog)
    assertEquals(201_558, carWithTime.lapTimeMs)
    assertEquals(catalog.entries.first { it.kind == com.brainage04.idaccompanion.catalog.EntryKind.Car && it.title.contains("(GDBF)") }.id, carWithTime.carId(catalog))
    val fullCarWithTime = parseResult("CAR: SILEIGHTY 3:21.558", catalog)
    assertEquals(201_558, fullCarWithTime.lapTimeMs)
    assertNotNull(fullCarWithTime.carId(catalog))
    val mergedReconciled = reconcileOcrLines(
        listOf(OcrLine("Goal Time 2'26\"6Té 1'02\"123", 0, 0, 300, 20)),
        listOf(OcrLine("1'02\"123", 180, 0, 300, 20)),
    )
    val mergedDraft = parse(*mergedReconciled.toTypedArray())
    assertNull(mergedDraft.lapTimeMs)
    assertEquals(listOf(62_123), mergedDraft.sectionSplitsMs)
    val timeAttackHeading = parseResult("TIME ATTACK\n秋名／下り\n2'26\"052", catalog)
    assertEquals(146_052, timeAttackHeading.lapTimeMs)
    assertTrue(timeAttackHeading.sectionSplitsMs.isEmpty())
    val timeAttackCropped = parseResult("TIME ATTACK\n1'02\"123\nGoal Time 2'26\"6Té")
    assertNull(timeAttackCropped.lapTimeMs)
    assertEquals(listOf(62_123), timeAttackCropped.sectionSplitsMs)
    for (text in listOf(
        "Goal Time\n2'26\"6Té 1'02\"123 2'03\"456",
        "ゴールタイム\n2'26\"6Té 1'02\"123 2'03\"456",
    )) {
        val croppedTwoSplits = parseResult(text)
        assertNull(croppedTwoSplits.lapTimeMs, text)
        assertEquals(listOf(62_123, 123_456), croppedTwoSplits.sectionSplitsMs, text)
    }
    val timeAttackOnly = parseResult("TIME ATTACK 2'26\"052")
    assertEquals(146_052, timeAttackOnly.lapTimeMs)
    assertTrue(timeAttackOnly.sectionSplitsMs.isEmpty())
    val timeOver = parseResult("TIME OVER 2'26\"052")
    assertEquals(146_052, timeOver.lapTimeMs)
    assertTrue(timeOver.sectionSplitsMs.isEmpty())
    val timeAttackSecondLabel = parseResult("TIME ATTACK TIME: 2'26\"6Té\n1'02\"123")
    assertNull(timeAttackSecondLabel.lapTimeMs)
    assertEquals(listOf(62_123), timeAttackSecondLabel.sectionSplitsMs)
    val timeAttackSecondValid = parseResult("TIME ATTACK TIME: 2'26\"052")
    assertEquals(146_052, timeAttackSecondValid.lapTimeMs)
    assertTrue(timeAttackSecondValid.sectionSplitsMs.isEmpty())
    val attackLabelReconcile = reconcileOcrLines(
        listOf(OcrLine("1'02\"123", 0, 0, 200, 20)),
        listOf(OcrLine("TIME ATTACK 1'02\"1Té", 0, 0, 260, 20)),
    )
    val attackDraft = parse(*attackLabelReconcile.toTypedArray(), "Goal Time 2'26\"6Té")
    assertNull(attackDraft.lapTimeMs)
    assertEquals(listOf(62_123), attackDraft.sectionSplitsMs)
    val attackEvidence = reconcileOcrLines(
        listOf(OcrLine("TIME ATTACK 1'02\"123", 0, 0, 200, 20), OcrLine("2'03\"456", 0, 30, 120, 50)),
        listOf(OcrLine("Goal Time 2'26\"6Té 1'02\"123 2'03\"456", 0, 0, 300, 50)),
    )
    val attackEvidenceDraft = parse(*attackEvidence.toTypedArray())
    assertNull(attackEvidenceDraft.lapTimeMs)
    assertEquals(listOf(62_123, 123_456), attackEvidenceDraft.sectionSplitsMs)
    val sectionLabelTransfer = listOf(
        listOf(OcrLine("1'02\"123 3'21\"558", 0, 0, 260, 20)) to
            listOf(OcrLine("セクション1", 0, 0, 100, 20), OcrLine("ゴールタイム 3'21\"558", 110, 0, 260, 20)),
        listOf(OcrLine("セクション1", 0, 0, 100, 20), OcrLine("ゴールタイム 3'21\"558", 110, 0, 260, 20)) to
            listOf(OcrLine("1'02\"123 3'21\"558", 0, 0, 260, 20)),
    )
    for ((primary, secondary) in sectionLabelTransfer) {
        val transferred = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
        assertEquals(201_558, transferred.lapTimeMs)
        assertEquals(listOf(62_123), transferred.sectionSplitsMs)
    }
    for ((primary, secondary) in listOf(
        listOf(OcrLine("SECTION1 1'02\"123 3'21\"558", 0, 0, 260, 20)) to listOf(OcrLine("Goal Time 3'21\"558", 100, 0, 260, 20)),
        listOf(OcrLine("Goal Time 3'21\"558", 100, 0, 260, 20)) to listOf(OcrLine("SECTION1 1'02\"123 3'21\"558", 0, 0, 260, 20)),
    )) {
        val sectionMerged = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
        assertEquals(201_558, sectionMerged.lapTimeMs)
        assertEquals(listOf(62_123), sectionMerged.sectionSplitsMs)
    }
    for ((primary, secondary) in listOf(
        listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)) to listOf(OcrLine("1'02\"123 3'21\"556", 0, 0, 260, 20)),
        listOf(OcrLine("1'02\"123 3'21\"556", 0, 0, 260, 20)) to listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)),
    )) {
        val disagreement = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
        assertEquals(201_556, disagreement.lapTimeMs)
        assertEquals(listOf(62_123), disagreement.sectionSplitsMs)
    }
    for ((primary, secondary) in listOf(
        listOf(OcrLine("Goal Time 3'21\"558 1'02\"123", 0, 0, 300, 20)) to listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)),
        listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)) to listOf(OcrLine("Goal Time 3'21\"558 1'02\"123", 0, 0, 300, 20)),
    )) {
        val alreadyLabelled = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
        assertEquals(201_558, alreadyLabelled.lapTimeMs)
        assertEquals(listOf(62_123), alreadyLabelled.sectionSplitsMs)
    }
    for ((primary, secondary) in listOf(
        listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 260, 20)) to listOf(OcrLine("1'02\"123 2'03\"456", 0, 0, 260, 20)),
        listOf(OcrLine("1'02\"123 2'03\"456", 0, 0, 260, 20)) to listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 260, 20)),
    )) {
        val farSplit = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
        assertEquals(201_558, farSplit.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), farSplit.sectionSplitsMs)
    }
    for (label in listOf("TIME", "タイム")) {
        for ((primary, secondary) in listOf(
            listOf(OcrLine("$label 3'21\"558", 0, 0, 200, 20)) to
                listOf(OcrLine("SECTION1 1'02\"123 3'21\"558", 0, 0, 260, 20)),
            listOf(OcrLine("SECTION1 1'02\"123 3'21\"558", 0, 0, 260, 20)) to
                listOf(OcrLine("$label 3'21\"558", 0, 0, 200, 20)),
        )) {
            val timerTransfer = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
            assertEquals(201_558, timerTransfer.lapTimeMs, label)
            assertEquals(listOf(62_123), timerTransfer.sectionSplitsMs, label)
        }
    }
    for ((primary, secondary) in listOf(
        listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)) to listOf(OcrLine("ゴールタイム 3'21\"556", 0, 0, 200, 20)),
        listOf(OcrLine("ゴールタイム 3'21\"556", 0, 0, 200, 20)) to listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)),
    )) {
        val singleGoal = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
        assertTrue(singleGoal.lapTimeMs == 201_556 || singleGoal.lapTimeMs == 201_558)
        assertTrue(singleGoal.sectionSplitsMs.isEmpty())
    }
    for ((primary, secondary) in listOf(
        listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)) to listOf(OcrLine("Goal Time 3'21\"556 1'02\"123", 0, 0, 300, 20)),
        listOf(OcrLine("Goal Time 3'21\"556 1'02\"123", 0, 0, 300, 20)) to listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)),
    )) {
        val mergedGoal = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
        assertEquals(201_556, mergedGoal.lapTimeMs)
        assertEquals(listOf(62_123), mergedGoal.sectionSplitsMs)
    }
    for ((primary, secondary) in listOf(
        listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)) to listOf(OcrLine("BEST TIME 3'20\"000 1'02\"123", 0, 0, 300, 20)),
        listOf(OcrLine("BEST TIME 3'20\"000 1'02\"123", 0, 0, 300, 20)) to listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)),
    )) {
        val nearBest = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
        assertEquals(201_558, nearBest.lapTimeMs)
        assertEquals(listOf(62_123), nearBest.sectionSplitsMs)
    }
    for ((primary, secondary) in listOf(
        listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)) to listOf(OcrLine("BEST TIME 3'21\"558 1'02\"123", 0, 0, 300, 20)),
        listOf(OcrLine("BEST TIME 3'21\"558 1'02\"123", 0, 0, 300, 20)) to listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)),
    )) {
        val tiedBest = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
        assertEquals(201_558, tiedBest.lapTimeMs)
        assertEquals(listOf(62_123), tiedBest.sectionSplitsMs)
    }
    val spanningFarSplits = reconcileOcrLines(
        listOf(OcrLine("1'02\"123", 0, 0, 120, 20), OcrLine("2'03\"456", 0, 30, 120, 50)),
        listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 50)),
    )
    val farSplitEvidence = parse(*spanningFarSplits.toTypedArray())
    assertEquals(201_558, farSplitEvidence.lapTimeMs)
    assertEquals(listOf(62_123, 123_456), farSplitEvidence.sectionSplitsMs)
        for ((primary, secondary) in listOf(
            listOf(OcrLine("3'21\"558", 100, 0, 200, 20)) to listOf(OcrLine("ゴールタイム 3'21\"55B", 0, 0, 200, 20)),
            listOf(OcrLine("ゴールタイム 3'21\"55B", 0, 0, 200, 20)) to listOf(OcrLine("3'21\"558", 100, 0, 200, 20)),
        )) {
            val complementary = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
            assertEquals(201_558, complementary.lapTimeMs)
            assertTrue(complementary.sectionSplitsMs.isEmpty())
        }
        val croppedMergeLabel = reconcileOcrLines(
            listOf(OcrLine("Goal Time 2'26\"6Té", 0, 0, 200, 20)),
            listOf(OcrLine("1'02\"123 2'26\"6Té", 0, 0, 260, 20)),
        )
    val croppedMergeDraft = parse(*croppedMergeLabel.toTypedArray())
    assertNull(croppedMergeDraft.lapTimeMs)
    assertEquals(listOf(62_123), croppedMergeDraft.sectionSplitsMs)
    val timeAttackInlineCropped = parseResult("TIME ATTACK 1'02\"123\nGoal Time 2'26\"6Té")
    assertNull(timeAttackInlineCropped.lapTimeMs)
    assertEquals(listOf(62_123), timeAttackInlineCropped.sectionSplitsMs)
    val timeAttackInlineValid = parseResult("TIME ATTACK 1'02\"123\nGoal Time 3'21\"558")
    assertEquals(201_558, timeAttackInlineValid.lapTimeMs)
    assertEquals(listOf(62_123), timeAttackInlineValid.sectionSplitsMs)
    for ((primary, secondary) in listOf(
        listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)) to listOf(OcrLine("1'02\"123 3'21\"558", 0, 0, 260, 20)),
        listOf(OcrLine("1'02\"123 3'21\"558", 0, 0, 260, 20)) to listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 20)),
    )) {
        val mergedReading = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
        assertEquals(201_558, mergedReading.lapTimeMs)
        assertEquals(listOf(62_123), mergedReading.sectionSplitsMs)
    }
    for ((splitTop, finishTop) in listOf(0 to 30, 30 to 0)) {
        for ((primary, secondary) in listOf(
            listOf(OcrLine("1'02\"123", 0, splitTop, 120, splitTop + 20), OcrLine("3'21\"558", 0, finishTop, 120, finishTop + 20)) to
                listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 50)),
            listOf(OcrLine("Goal Time 3'21\"558", 0, 0, 200, 50)) to
                listOf(OcrLine("1'02\"123", 0, splitTop, 120, splitTop + 20), OcrLine("3'21\"558", 0, finishTop, 120, finishTop + 20)),
        )) {
            val ordered = parse(*reconcileOcrLines(primary, secondary).toTypedArray())
            assertEquals(201_558, ordered.lapTimeMs)
            assertEquals(listOf(62_123), ordered.sectionSplitsMs)
        }
    }
    val driverSnow = parseResult("DRIVER:\nSnow\n秋名／下り", catalog)
    assertEquals("Snow", driverSnow.driverName)
    assertEquals("", driverSnow.weather)
    assertEquals("下り", driverSnow.direction)
    assertNotNull(driverSnow.courseId(catalog))
    val driverRoute = parseResult("DRIVER:\n下り\n秋名／上り", catalog)
    assertEquals("下り", driverRoute.driverName)
    assertEquals("上り", driverRoute.direction)
    val nextLineDriverCode = parseResult("DRIVER:\nEG6\nGRADE: E5\nGoal Time 2:26.052", catalog)
    assertEquals("EG6", nextLineDriverCode.driverName)
    assertEquals("E5", nextLineDriverCode.grade)
    assertEquals("", nextLineDriverCode.carText)
    assertEquals(146_052, nextLineDriverCode.lapTimeMs)
        for ((text, expected) in listOf(
            "GAP\n+0:01.234 2:26.052" to 146_052,
            "GAP\n+0:01.234 2'26\"6Té" to null,
        )) {
            val gapHeading = parseResult(text)
            assertEquals(expected, gapHeading.lapTimeMs, text)
            assertTrue(gapHeading.sectionSplitsMs.isEmpty(), text)
        }
        assertNull(parseResult("GAP\n+0:01.234", catalog).lapTimeMs)
        for (title in listOf("IMPREZA WRX STI (GDBF)", "IMPREZA WRX STi (GDBA)", "STI S207 NBR CHALLENGE PACKAGE (VAB)", "SILVIA K's (S13)")) {
            assertNotNull(parseResult(title).carId(catalog), title)
        }
        assertEquals("GDBF", scanCarCode("IMPREZA WRX STI (GDBF)"))
        assertEquals("SS5", parseResult("走り屋グレード SS5").grade)
        assertEquals("XX1", parseResult("走り屋グレード XX1").grade)
        val twoLetterBadge = parseResult("セガ2 SS5")
        assertEquals("セガ2", twoLetterBadge.driverName)
        assertEquals("SS5", twoLetterBadge.grade)
        assertEquals("AE86", parseResult("SS5\nAE86").carText)

        val signedGap = reconcileOcrLines(
            listOf(OcrLine("2:26.052", 0, 0, 100, 20), OcrLine("0:01.234", 0, 30, 100, 50)),
            listOf(OcrLine("Goal Time 2:26.052 +0:01.234", 0, 0, 260, 50)),
        )
        val signedDraft = parse(*signedGap.toTypedArray())
        assertEquals(146_052, signedDraft.lapTimeMs)
        assertTrue(signedDraft.sectionSplitsMs.isEmpty())

        for (text in listOf(
            "BEST TIME\n2:15.001\nGoal Time 2'26\"6Té",
            "ベストタイム\n2:15.001\nゴールタイム 2'26\"6Té",
        )) {
            val croppedBest = parseResult(text)
            assertNull(croppedBest.lapTimeMs, text)
            assertTrue(croppedBest.sectionSplitsMs.isEmpty(), text)
        }
        for (text in listOf(
            "SECTION1 1:02.123 Goal Time 3:21.558",
            "Goal Time 3:21.558 SECTION1 1:02.123",
            "1:02.123 Goal Time 3:21.558",
            "セクション1 1'02\"123 ゴールタイム 3'21\"558",
            "ゴールタイム 3'21\"558 セクション1 1'02\"123",
        )) {
            val mixed = parseResult(text)
            assertEquals(201_558, mixed.lapTimeMs, text)
            assertEquals(listOf(62_123), mixed.sectionSplitsMs, text)
        }

        for (spanningText in listOf("SECTION1 1:02.123 Goal Time 3:21.558", "Goal Time 3:21.558 SECTION1 1:02.123")) {
            val spanningChildren = reconcileOcrLines(
                listOf(OcrLine("1:02.123", 0, 0, 100, 20), OcrLine("3:21.558", 0, 30, 100, 50)),
                listOf(OcrLine(spanningText, 0, 0, 260, 50)),
            )
            val spanningDraft = parse(*spanningChildren.toTypedArray())
            assertEquals(201_558, spanningDraft.lapTimeMs, spanningText)
            assertEquals(listOf(62_123), spanningDraft.sectionSplitsMs, spanningText)
        }

        val sameRowFinish = reconcileOcrLines(
            listOf(OcrLine("3'21\"558", 110, 0, 200, 20), OcrLine("ゴールタイム", 0, 4, 100, 24)),
            emptyList(),
        )
        assertEquals(listOf("ゴールタイム", "3'21\"558"), sameRowFinish)
        val sameRowDraft = parse(*sameRowFinish.toTypedArray())
        assertEquals(201_558, sameRowDraft.lapTimeMs)
        assertTrue(sameRowDraft.sectionSplitsMs.isEmpty())

        val lowerChildFirst = reconcileOcrLines(
            listOf(
                OcrLine("2'03\"456", 0, 70, 120, 90),
                OcrLine("1'02\"123 2'03\"456", 0, 40, 200, 90),
            ),
            listOf(OcrLine("1'02\"123", 0, 40, 120, 60)),
        )
        assertEquals(listOf("1'02\"123", "2'03\"456"), lowerChildFirst)
        val childOrderDraft = parse(*lowerChildFirst.toTypedArray(), "ゴールタイム 3'21\"558")
        assertEquals(201_558, childOrderDraft.lapTimeMs)
        assertEquals(listOf(62_123, 123_456), childOrderDraft.sectionSplitsMs)
    }

    @Test
    fun `a bare location does not select one of several leaderboard variants`() {
        assertNull(parse("コース 秋名", "ゴールタイム 3'21\"558").courseId(catalog))
        assertNull(parse("秋名").courseId(catalog))
        assertEquals(
            courseIdByName("秋名（雪）／下り"),
            parse("コース 秋名", "天候 雪", "ルート 下り", "ゴールタイム 3'21\"558").courseId(catalog),
        )
    }

    @Test
    fun `gaps and non-time numbers are not splits`() {
        val draft = parse(
            "ゴールタイム 3'21\"558",
            "差 +1'02\"003",
            "残り時間 18m",
            "獲得合計 +500",
        )
        assertEquals(201_558, draft.lapTimeMs)
        assertEquals(emptyList<Int>(), draft.sectionSplitsMs)
    }

    @Test
    fun `driver and grade are read from labels or from the text beside a grade badge`() {
        val sameLine = parse("セガ2 E4")
        assertEquals("セガ2", sameLine.driverName)
        assertEquals("E4", sameLine.grade)

        val separateLines = parse("セガ2", "E4")
        assertEquals("セガ2", separateLines.driverName)
        assertEquals("E4", separateLines.grade)

        val labeled = parse("ドライバー タカシ", "B6")
        assertEquals("タカシ", labeled.driverName)
        assertEquals("B6", labeled.grade)

        val english = parse("DRIVER: TAKUMI", "GRADE: B6")
        assertEquals("TAKUMI", english.driverName)
        assertEquals("B6", english.grade)

        val nextLine = parse("ドライバー", "タカシ", "B6")
        assertEquals("タカシ", nextLine.driverName)
        assertEquals("B6", nextLine.grade)

        val fullWidth = parse("セガ2 Ｅ４")
        assertEquals("セガ2", fullWidth.driverName)
        assertEquals("E4", fullWidth.grade)

        val lowercase = parse("セガ2 e4")
        assertEquals("セガ2", lowercase.driverName)
        assertEquals("E4", lowercase.grade)

        val none = parse("3'21\"558")
        assertEquals("", none.driverName)
        assertEquals("", none.grade)
    }

    @Test
    fun `a labelled grade wins over the badge beside the driver`() {
        val inline = parse("セガ2 E4", "走り屋グレード E5")
        assertEquals("セガ2", inline.driverName)
        assertEquals("E5", inline.grade)

        val nextLine = parse("セガ2 E4", "走り屋グレード", "E5")
        assertEquals("セガ2", nextLine.driverName)
        assertEquals("E5", nextLine.grade)

        val badgeOnly = parse("セガ2 E4", "YOU WIN!", "ONLINE RANK", "B6")
        assertEquals("セガ2", badgeOnly.driverName)
        assertEquals("E4", badgeOnly.grade)
    }

    @Test
    fun `course weather and direction parse from slashed names and labels`() {
        val clearDownhill = parse("秋名／下り")
        assertEquals("秋名/下り", clearDownhill.courseText)
        assertEquals("", clearDownhill.weather)
        assertEquals("下り", clearDownhill.direction)

        val snowDownhill = parse("秋名（雪）／下り")
        assertEquals("秋名(雪)/下り", snowDownhill.courseText)
        assertEquals("雪", snowDownhill.weather)
        assertEquals("下り", snowDownhill.direction)

        val rainUphill = parse("秋名（雨）／上り")
        assertEquals("雨", rainUphill.weather)
        assertEquals("上り", rainUphill.direction)

        val leftLoop = parse("秋名湖／左回り")
        assertEquals("左周り", leftLoop.direction)
        val rightLoop = parse("碓氷／右回り")
        assertEquals("右周り", rightLoop.direction)

        val withTime = parse("秋名／下り 3'21\"558")
        assertEquals("秋名/下り", withTime.courseText)
        assertEquals("下り", withTime.direction)
        assertEquals(201_558, withTime.lapTimeMs)

        val labelled = parse("コース 秋名", "天候 雪", "ルート 下り", "ゴールタイム 3'21\"558")
        assertEquals("秋名", labelled.courseText)
        assertEquals("雪", labelled.weather)
        assertEquals("下り", labelled.direction)
        assertEquals(201_558, labelled.lapTimeMs)

        val english = parse(
            "COURSE: Mt. Akina (Snow) – Downhill",
            "WEATHER: Snow",
            "ROUTE: Downhill",
            "LAP TIME 3:21.558",
        )
        assertEquals("Mt. Akina (Snow) – Downhill", english.courseText)
        assertEquals("雪", english.weather)
        assertEquals("下り", english.direction)
        assertEquals(201_558, english.lapTimeMs)

        val standalone = parse("秋名／下り", "雪")
        assertEquals("秋名/下り", standalone.courseText)
        assertEquals("雪", standalone.weather)
        assertEquals("下り", standalone.direction)

        val clear = parse("天候 晴", "秋名／上り")
        assertEquals("晴れ", clear.weather)
        assertEquals("上り", clear.direction)

        val missing = parse("3'21\"558")
        assertEquals("", missing.courseText)
        assertEquals("", missing.weather)
        assertEquals("", missing.direction)
    }

    @Test
    fun `car text is read from its label or from a parenthesised car code`() {
        val labelled = parse("使用車種 SPRINTER TRUENO GT-APEX (AE86)")
        assertEquals("SPRINTER TRUENO GT-APEX (AE86)", labelled.carText)

        val english = parse("CAR SPRINTER TRUENO GT-APEX (AE86)")
        assertEquals("SPRINTER TRUENO GT-APEX (AE86)", english.carText)

        val code = parse("COROLLA LEVIN GT-APEX (AE86)")
        assertEquals("COROLLA LEVIN GT-APEX (AE86)", code.carText)

        val fullWidth = parse("SPRINTER TRUENO GT-APEX （ＡＥ８６）")
        assertEquals("SPRINTER TRUENO GT-APEX (AE86)", fullWidth.carText)

        val codeOnly = parse("AE86")
        assertEquals("AE86", codeOnly.carText)

        val noCode = parse("CAR SILEIGHTY")
        assertEquals("SILEIGHTY", noCode.carText)

        val courseParens = parse("秋名（雪）／下り")
        assertEquals("", courseParens.carText)

        val weatherParens = parse("COURSE: Mt. Akina (Snow) – Downhill")
        assertEquals("", weatherParens.carText)
    }

    @Test
    fun `course text maps to the catalog entry including weather and route variants`() {
        val cases = listOf(
            "秋名／下り" to "秋名／下り",
            "秋名（雪）／下り" to "秋名（雪）／下り",
            "秋名（雨）／上り" to "秋名（雨）／上り",
            "秋名湖／左周り" to "秋名湖／左周り",
            "碓氷（雪）／右周り" to "碓氷（雪）／右周り",
            "赤城（雪）／下り" to "赤城（雪）／下り",
        )
        for ((input, catalogName) in cases) {
            val draft = parseResult(input)
            assertEquals(courseIdByName(catalogName), draft.courseId(catalog), input)
        }

        assertEquals(courseIdByName("秋名湖／左周り"), parse("秋名湖／左回り").courseId(catalog))
        assertEquals(courseIdByName("碓氷／右周り"), parse("碓氷／右回り").courseId(catalog))
        assertEquals(courseIdByName("秋名（雪）／下り"), parse("秋名／下り", "雪").courseId(catalog))
        assertEquals(courseIdByName("秋名（雪）／下り"), parse("コース 秋名", "天候 雪", "ルート 下り").courseId(catalog))
        assertEquals(
            courseIdByName("秋名（雪）／下り"),
            parse("COURSE: Mt. Akina (Snow) – Downhill", "WEATHER: Snow", "ROUTE: Downhill").courseId(catalog),
        )
        assertEquals(
            courseIdByName("碓氷（雪）／右周り"),
            parseResult("Usui (Snow) – Right loop").courseId(catalog),
        )
    }

    @Test
    fun `car text maps to the catalog entry by name or code`() {
        val gtApex = carIdByName("SPRINTER TRUENO GT-APEX (AE86)")
        assertEquals(gtApex, parse("使用車種 SPRINTER TRUENO GT-APEX (AE86)").carId(catalog))
        assertEquals(gtApex, parse("CAR SPRINTER TRUENO GT-APEX (AE86)").carId(catalog))
        assertEquals(gtApex, parse("SPRINTER TRUENO GT-APEX （ＡＥ８６）").carId(catalog))

        val levin = carIdByName("COROLLA LEVIN GT-APEX (AE86)")
        assertEquals(levin, parse("COROLLA LEVIN GT-APEX (AE86)").carId(catalog))

        val twoDoor = carIdByName("SPRINTER TRUENO 2door GT-APEX (AE86)")
        assertEquals(twoDoor, parse("SPRINTER TRUENO 2door GT-APEX (AE86)").carId(catalog))

        val sileighty = carIdByName("SILEIGHTY")
        assertEquals(sileighty, parse("CAR SILEIGHTY").carId(catalog))

        assertNull(parse("AE86").carId(catalog))
        assertNull(parse("秋名／下り").carId(catalog))
        assertNull(parse("CAR NOT A REAL CAR (ZZZZ99)").carId(catalog))
        assertNull(ScanDraft().carId(catalog))
    }

    @Test
    fun `missing or unknown courses leave the catalog id empty`() {
        assertNull(ScanDraft().courseId(catalog))
        assertNull(parse("ゴールタイム 3'21\"558").courseId(catalog))
        assertNull(parse("存在しないコース／下り").courseId(catalog))
        assertNull(parse("COURSE: No Such Track – Downhill").courseId(catalog))
    }

    @Test
    fun `raw lines are trimmed and blank lines are dropped`() {
        val draft = parseResult("\n  秋名／下り  \n\n 3'21\"558 \n")
        assertEquals(listOf("秋名／下り", "3'21\"558"), draft.rawLines)
        assertEquals("秋名/下り", draft.courseText)
        assertEquals(201_558, draft.lapTimeMs)
    }

    @Test
    fun `garbage text never throws`() {
        for (text in listOf("???", "::::", "😀", "((((")) {
            assertEquals(ScanDraft(rawLines = listOf(text)), parseResult(text), text)
        }
        assertEquals(ScanDraft(), parseResult(""))
        assertEquals(ScanDraft(), parseResult("   "))
        assertNull(parseResult("1'99\"999").lapTimeMs)
        assertNull(parseResult("1'99\"999 2:77.888").lapTimeMs)
        assertNull(parseResult("99'99\"9999").lapTimeMs)
        assertEquals("", parseResult("ゴールタイム").driverName)
        val long = parseResult("秋名／下り".repeat(200))
        assertEquals(1, long.rawLines.size)
        val longGrade = parseResult("E".repeat(500) + "4")
        assertEquals("", longGrade.grade)
    }

    @Test
    fun `a draft with only a course and car still resolves both ids`() {
        val draft = ScanDraft(courseText = "秋名（雪）／下り", carText = "SPRINTER TRUENO GT-APEX (AE86)")
        assertNotNull(draft.courseId(catalog))
        assertNotNull(draft.carId(catalog))
        assertEquals(courseIdByName("秋名（雪）／下り"), draft.courseId(catalog))
        assertEquals(carIdByName("SPRINTER TRUENO GT-APEX (AE86)"), draft.carId(catalog))
    }
}

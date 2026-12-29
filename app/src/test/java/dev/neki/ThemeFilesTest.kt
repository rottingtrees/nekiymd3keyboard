package dev.neki

import androidx.datastore.preferences.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ThemeFilesTest {
    @Test fun pauseOnlyVisibleLiveBackgroundInSaver() {
        val p = mutablePreferencesOf(backgroundMotion to 1)
        for (profile in Profile.entries) {
            p[powerMode] = profile.ordinal
            assertEquals(profile == Profile.SAVER,p.pauseIdleBackground)
        }
        p[powerMode] = Profile.SAVER.ordinal
        for (key in listOf(boardOpacity,backgroundStrength,backgroundMotion)) {
            val old = p[key]
            p[key] = 0
            assertFalse(p.pauseIdleBackground)
            if (old == null) p.remove(key) else p[key] = old
        }
        p[animations] = false
        assertFalse(p.pauseIdleBackground)
    }

    @Test fun replaceOnlyAfterConfirmingOriginalName() {
        val shelf = mutablePreferencesOf()
        val first = ThemeFiles.encode(mutablePreferencesOf(radius to 20)).toString()
        val second = ThemeFiles.encode(mutablePreferencesOf(radius to 40)).toString()
        val key = stringPreferencesKey("Ночь")
        assertNull(storeTheme(shelf,key.name,first,null))
        assertEquals(key.name,storeTheme(shelf,"ночь",second,null))
        assertEquals(first,shelf[key])
        assertNull(storeTheme(shelf,"НОЧЬ",second,key.name))
        assertEquals(second,shelf[key])
        assertEquals(1,shelf.asMap().size)
        assertThrows(IllegalArgumentException::class.java) { storeTheme(shelf," ",first,null) }
    }

    @Test fun particleSettingsRoundTripAndOldThemesDisableThem() {
        val source = mutablePreferencesOf(particles to true,particleCount to 16,particleSize to 36,
            particleShape to 4,particleMotion to 1,particlePalette to 2,particleImage to "a".repeat(64))
        assertEquals(source,ThemeFiles.decode(ThemeFiles.encode(source)))
        ThemeFiles.apply(source,emptyPreferences())
        assertTrue(source.asMap().isEmpty())
    }

    @Test fun customLookSurvivesBackupAndThemeImport() {
        val source = mutablePreferencesOf(shapeKey to CUSTOM_SHAPE,cornerType to 1,
            backgroundMotion to 2,backgroundSpeed to 250,backgroundStrength to 70,
            particles to true,particleSpeed to 25,particleSpin to 300,particleGravity to 0,
            particleOpacity to 42,particleMix to 1057,mainFace to "caveat")
        corners.forEachIndexed { i,k -> source[k] = 8*i }
        assertEquals(source,ThemeFiles.decode(ThemeFiles.encode(source)))
        assertEquals(source,ThemeFiles.snapshot(Backup.decode(Backup.encode(source))))
        assertEquals(listOf(0,5,10),source.selectedParticles())
        source[particleMix] = 16
        assertEquals(listOf(0),source.selectedParticles())
        source[particleImage] = "a".repeat(64)
        assertEquals(listOf(4),source.selectedParticles())
    }

    @Test fun transformsMoveSizesAndCutsTogether() {
        for (mask in 0..15) {
            val data = mutablePreferencesOf(shapeKey to CUSTOM_SHAPE,cornerType to 2,cutCorners to mask)
            val values = listOf(0,8,24,50)
            corners.forEachIndexed { i,key -> data[key] = values[i] }
            data.transformCorners(CornerTransform.FLIP_VERTICAL)
            assertEquals(values.reversed(),corners.map { data[it] })
            assertEquals(Integer.reverse(mask) ushr 28,data[cutCorners])
            data.transformCorners(CornerTransform.FLIP_VERTICAL)
            assertEquals(values,corners.map { data[it] })
            assertEquals(mask,data[cutCorners])
            data.transformCorners(CornerTransform.CLOCKWISE)
            assertEquals(listOf(50,0,8,24),corners.map { data[it] })
            assertEquals(((mask shl 1) and 15) or (mask shr 3),data[cutCorners])
            repeat(3) { data.transformCorners(CornerTransform.CLOCKWISE) }
            assertEquals(values,corners.map { data[it] })
            assertEquals(mask,data[cutCorners])
            data.transformCorners(CornerTransform.MIRROR)
            assertEquals(listOf(8,0,50,24),corners.map { data[it] })
            assertEquals(((mask and 5) shl 1) or ((mask and 10) shr 1),data[cutCorners])
            assertEquals(data,ThemeFiles.decode(ThemeFiles.encode(data)))
            data.transformCorners(CornerTransform.MIRROR)
            assertEquals(values,corners.map { data[it] })
            assertEquals(mask,data[cutCorners])
        }
        val defaults = mutablePreferencesOf()
        defaults.transformCorners(CornerTransform.CLOCKWISE)
        assertEquals(listOf(4,42,12,30),corners.map { defaults[it] })
        assertEquals(10,defaults[cutCorners])
    }

    @Test fun linkedEditsOnlyChangeTheChosenCorners() {
        val groups = mapOf(
            CornerGroup.SINGLE to listOf(1,2,4,8),
            CornerGroup.ROW to listOf(3,3,12,12),
            CornerGroup.COLUMN to listOf(9,6,6,9),
            CornerGroup.DIAGONAL to listOf(5,10,5,10),
            CornerGroup.ALL to listOf(15,15,15,15)
        )
        for ((group,masks) in groups) for (i in corners.indices) {
            val values = mutablePreferencesOf(shapeKey to CUSTOM_SHAPE,cornerType to 2)
            values[corners[i]] = 49
            values.linkSize(i,group)
            for (index in corners.indices) {
                if (masks[i] and (1 shl index) != 0) assertEquals(49,values[corners[index]])
                else assertNull(values[corners[index]])
            }
            values.setCornerCut(i,group,true)
            assertEquals(5 or masks[i],values[cutCorners])
            values.setCornerCut(i,group,false)
            assertEquals(5 and masks[i].inv(),values[cutCorners])
            assertEquals(values,ThemeFiles.decode(ThemeFiles.encode(values)))
        }
    }

    @Test fun newEffectsSurviveExportAndRefreshWhenSwitchingPowerModes() {
        assertEquals(listOf("Выкл.","Рябь","Лучи","Орбита","Ромбы"),touchNames)
        for (effect in 3..4) {
            val data = mutablePreferencesOf(touchEffect to effect,particleCount to 16,particles to true)
            val settings = data.particleSettings()
            data[powerMode] = Profile.SAVER.ordinal
            assertNotEquals(settings,data.particleSettings())
            val restored = ThemeFiles.decode(ThemeFiles.encode(data))
            assertEquals(effect,restored[touchEffect])
            assertEquals(16,restored[particleCount])
            assertNull(restored[powerMode])
            assertTrue(restored.hasReaction)
        }
    }

    @Test fun pointShapeAndSpecialKeysMixWithoutOverwritingEffects() {
        assertEquals("По точкам",shapeNames[POINT_SHAPE])
        assertEquals(0,packPoint(-1f,-7f))
        assertEquals(10200,packPoint(120f,100f))
        val source = mutablePreferencesOf(shapeKey to POINT_SHAPE,finishKey to 2,waveKey to true,
            particlePalette to 3,particleTint to 0xff23abcd.toInt(),particleMotion to 2,particleAngle to 355)
        for (i in pointKeys.indices) {
            source[pointKeys[i]] = packPoint(i*10f,100f-i*7f)
            assertEquals(i*10f,source.vertex(i).x,0f)
            assertEquals(100f-i*7f,source.vertex(i).y,0f)
        }
        overrides.forEachIndexed { i,k -> source[k] = i }
        val copy = ThemeFiles.decode(ThemeFiles.encode(source))
        assertEquals(source,copy)
        val target = mutablePreferencesOf()
        target.borrow(copy,ThemeSection.SHAPE)
        assertNull(target[waveKey])
        assertNull(target[particleTint])
        target.borrow(copy,ThemeSection.FX)
        assertEquals(source,target)
        target.applyLook(Look.CLASSIC)
        assertNull(target[waveKey])
        assertNull(target[finishKey])
        overrides.forEach { assertNull(target[it]) }
    }

    @Test fun traceAndPagePreferencesArePersonalAndSurviveBackup() {
        val data = mutablePreferencesOf(traceStyle to 2,traceOpacity to 60,transitionKey to 1,
            mainFace to "lobster",smallFace to "russoone",personalWords to emptySet<String>())
        assertEquals(data,Backup.decode(Backup.encode(data)))
        val theme = ThemeFiles.snapshot(data)
        assertNull(theme[traceStyle])
        assertNull(theme[traceOpacity])
        assertNull(theme[transitionKey])
        assertEquals("lobster",theme[mainFace])
        assertEquals("russoone",theme[smallFace])
    }

    @Test fun templatesRemainEditableAndPortable() {
        val data = mutablePreferencesOf(shapeKey to CUSTOM_SHAPE, radius to 27)
        for (template in CornerTemplate.entries) {
            data.applyCorners(template)
            assertEquals(template.sizes,corners.map { data[it] })
            assertEquals(template.cuts,data[cutCorners])
            assertEquals(if (template.cuts == 0) 0 else 2,data[cornerType])
            data[corners[0]] = 17
            val copy = ThemeFiles.decode(ThemeFiles.encode(data))
            assertEquals(data,copy)
            assertEquals(27,copy[radius])
        }
    }

    @Test fun effectsAndActionShapesMixIndependently() {
        val source = mutablePreferencesOf(touchIntensity to 80,touchTime to 900,touchRadius to 40)
        source.applyLook(Look.FIREWORKS)
        val target = mutablePreferencesOf(personalWords to emptySet<String>())
        target.applyLook(Look.SONAR)
        target.borrow(source,ThemeSection.SHAPE)
        assertEquals(2,target[actionShapeKey])
        assertEquals(1,target[touchEffect])
        assertTrue(target.hasReaction)
        assertFalse(target.hasParticles)
        target.borrow(source,ThemeSection.FX)
        assertEquals(2,target[touchEffect])
        assertEquals(900,target[touchTime])
        assertEquals(40,target[touchRadius])
        assertEquals(80,target[touchIntensity])
        assertEquals(target,Backup.decode(Backup.encode(target)))
        target[touchIntensity] = 0
        assertFalse(target.hasReaction)
        target[particles] = true
        assertTrue(target.hasParticles)
        target.applyLook(Look.CLASSIC)
        assertNull(target[touchEffect])
        assertNull(target[actionShapeKey])
    }

    @Test fun presetShapesAndThemesRemainValid() {
        assertEquals(23,CUSTOM_SHAPE)
        assertEquals("Бант",shapeNames[29])
        assertEquals("Цветок",shapeNames[Look.BLOOM.form])
        assertEquals("Звезда",shapeNames[Look.COSMOS.form])
        for (look in Look.entries.takeLast(6)) assertEquals(look.title,designs[look.palette].name)
        for (id in shapeNames.indices) {
            val data = mutablePreferencesOf(shapeKey to id)
            assertEquals(data,ThemeFiles.decode(ThemeFiles.encode(data)))
            assertEquals(id,Backup.decode(Backup.encode(data))[shapeKey])
        }
        assertEquals("Своя форма",shapeNames[CUSTOM_SHAPE])
        assertEquals(shapeNames.size,shapeNames.distinct().size)
        for (style in Look.entries) {
            val source = mutablePreferencesOf(backgroundMotion to 1)
            source.applyLook(style)
            assertNull(source[backgroundMotion])
            assertEquals(style.form,source[shapeKey])
            assertEquals(source,ThemeFiles.decode(ThemeFiles.encode(source)))
        }
    }

    @Test fun newSurfacesAndSpecialKeysRoundTrip() {
        assertEquals(listOf("Радиус","Капсула","Срез","Лист"),actionShapeNames.take(4))
        assertEquals(actionShapeNames.size,actionShapeNames.distinct().size)
        for (id in actionShapeNames.indices) {
            if (id > 0) assertNotNull(actionKeyOutline(id))
            val source = mutablePreferencesOf(actionShapeKey to id,finishKey to id % finishNames.size,
                finishOpacity to listOf(0,45,100)[id%3])
            overrides.forEachIndexed { i,k -> source[k] = (id+i) % actionShapeNames.size }
            val copy = mutablePreferencesOf()
            copy.borrow(ThemeFiles.decode(ThemeFiles.encode(source)),ThemeSection.SHAPE)
            assertEquals(source,copy)
            source[personalWords] = emptySet()
            assertEquals(source,Backup.decode(Backup.encode(source)))
            copy.applyLook(Look.PULSAR)
            assertNull(copy[finishOpacity])
        }
    }

    @Test fun newParticleMixSurvivesMotionChanges() {
        val ids = (15 until particleNames.size).toList()
        val mask = ids.fold(0) { bits,id -> bits or (1 shl id) }
        for (motion in particleMotions.indices) {
            val source = mutablePreferencesOf(particleMix to mask,particleMotion to motion,
                particles to true,particleShape to ids.last(),personalWords to emptySet())
            val copy = Backup.decode(Backup.encode(source))
            assertEquals(ids,copy.selectedParticles())
            assertEquals(source,copy)
        }
    }

    @Test fun mixedCornersAndWhirlSurviveBackup() {
        for (mask in 0..15) {
            val data = mutablePreferencesOf(shapeKey to 23,cornerType to 2,cutCorners to mask,
                particleShape to 14,particleMotion to 3,mainFace to "golostext",smallFace to "badscript")
            val restored = Backup.decode(Backup.encode(data))
            data.asMap().forEach { (key,value) -> assertEquals(value,restored.asMap()[key]) }
        }
    }

    @Test fun allBundledFontsHaveFilesAndLicenses() {
        val assets = listOf("src/main/assets","app/src/main/assets").map { java.io.File(it) }.first { it.isDirectory }
        for (id in builtInFonts.keys - "system") {
            assertTrue(id,assets.resolve("fonts/$id.ttf").length() > 1000L)
            assertTrue(id,assets.resolve("fonts/$id.txt").readText().contains("OPEN FONT LICENSE",true))
        }
    }

    @Test fun toolbarFrom121IsPreserved() {
        val order = Tool.entries.take(12).reversed()
        val state = mutablePreferencesOf(toolbarOrder to order.encoded())
        val restored = Backup.decode(Backup.encode(state))
        assertEquals(order + Tool.MACROS + Tool.THEMES,toolSequence(restored[toolbarOrder]))
    }

    @Test fun legacyToolbarRestoresWithNewToolsAppended() {
        val order = "HAND,BOARD,CLIPS,EMOJI,SIGNS,SETTINGS"
        val restored = Backup.decode(Backup.encode(mutablePreferencesOf(toolbarOrder to order)))
        assertEquals(Tool.HAND,toolSequence(restored[toolbarOrder]).first())
        assertEquals(Tool.entries.toSet(),toolSequence(restored[toolbarOrder]).toSet())
    }

    @Test fun roundTripAllBuiltInDesigns() {
        for (design in designs) {
            val source = mutablePreferencesOf()
            source.applyDesign(design)
            source[gradientAngle] = 315
            source[smallFace] = "rubik"
            source[mainFace] = "c".repeat(64)
            source[picture] = "a".repeat(64)
            source[pressLight] = false
            source[pressDepth] = 14
            source[slanted] = true
            source[hintSize] = 11
            val saved = ThemeFiles.encode(source).toString()
            assertEquals(source,ThemeFiles.decode(JSONObject(saved)))
        }
    }

    @Test fun applyOnlyChangesAppearance() {
        val active = mutablePreferencesOf(
            personalWords to setOf("личное"),
            recent to "recent emoji", powerMode to Profile.FAST.ordinal,
            booleanPreferencesKey(flags[7]) to false, height to 48, mainFace to "rubik")
        val clean = ThemeFiles.encode(active)
        for (sensitive in listOf("личное","recent emoji",flags[7],powerMode.name)) {
            assertFalse(clean.toString().contains(sensitive))
        }
        val other = ThemeFiles.encode(mutablePreferencesOf(pressDepth to 0))
        other.getJSONObject("look").put(flags[7],true).put(powerMode.name,0)
        ThemeFiles.apply(active,ThemeFiles.decode(other))
        assertEquals(0,active[pressDepth])
        assertNull(active[height])
        assertNull(active[mainFace])
        assertFalse(active.enabled(7))
        assertEquals(Profile.FAST,active.profile())
        assertEquals(setOf("личное"),active[personalWords])
        assertEquals("recent emoji",active[recent])
    }

    @Test fun invalidFilesAndSettingsAreRejected() {
        fun reject(key: String, value: Any) {
            val data = ThemeFiles.encode(emptyPreferences())
            data.getJSONObject("look").put(key,value)
            assertThrows(IllegalArgumentException::class.java) { ThemeFiles.decode(data) }
        }
        reject(particleCount.name,17)
        reject(particleImage.name,"rubik")
        reject(particleSize.name,-1)
        reject(particleShape.name,particleNames.size)
        reject(particleMix.name,1 shl particleNames.size)
        reject(particleSpeed.name,0)
        reject(backgroundMotion.name,4)
        reject(pointKeys.first().name,10201)
        reject(pointKeys.last().name,-1)
        reject(overrides[2].name,actionShapeNames.size)
        reject(finishKey.name,finishNames.size)
        reject(finishOpacity.name,101)
        reject(finishOpacity.name,-1)
        reject(particleAngle.name,360)
        reject(particlePalette.name,4)
        reject(actionShapeKey.name,actionShapeNames.size)
        reject(touchEffect.name,touchNames.size)
        reject(touchTime.name,0)
        reject(touchRadius.name,181)
        reject(touchIntensity.name,-1)
        reject(shapeKey.name,shapeNames.size)
        reject(cutCorners.name,16)
        reject(cornerType.name,3)
        reject(particleMotion.name,particleMotions.size)
        reject(corners[2].name,51)
        reject(height.name,0)
        reject(pressDepth.name,-1)
        reject(pressSpeed.name,101)
        reject(pressTime.name,15)
        reject(particleWind.name,-101)
        reject(particleSpread.name,201)
        reject(particleFade.name,0)
        reject(bounce.name,500)
        reject(picture.name,"../private")
        reject(picture.name,"manrope")
        reject(mainFace.name,"https://example.org")
        reject(smallFace.name,"/sdcard/f.ttf")
        val future = ThemeFiles.encode(emptyPreferences()).put("format","other")
        assertThrows(IllegalArgumentException::class.java) { ThemeFiles.decode(future) }
    }

    @Test fun speedProfilesPreserveAllEffects() {
        for (profile in Profile.entries) {
            val p = mutablePreferencesOf(powerMode to profile.ordinal)
            assertTrue(p.animateKeys && p.animateTheme && p.panelDuration > 0)
            p[animations] = false
            assertFalse(p.animateKeys || p.animateTheme || p.panelDuration > 0)
            p[panelMotion] = false
            p[animations] = true
            assertTrue(p.animateKeys && p.animateTheme)
            assertEquals(0,p.panelDuration)
            assertEquals(profile,p.profile())
        }
    }

    @Test fun undoBranchesExcludePrivateStateAndSpeed() {
        val p = mutablePreferencesOf(radius to 12,personalWords to setOf("private"))
        val history = ThemeHistory(p)
        p[powerMode] = 2
        history.record(p)
        assertNull(history.previous)
        p[radius] = 25
        history.record(p)
        assertNull(history.current[personalWords])
        ThemeFiles.apply(p,history.step(false))
        assertEquals(12,p[radius])
        assertEquals(2,p[powerMode])
        assertEquals(25,history.step(true)[radius])
        history.step(false)
        history.record(mutablePreferencesOf(radius to 44))
        assertNull(history.next)
        assertEquals(12,history.previous?.get(radius))
    }

    @Test fun photoPaletteKeepsDominantAndDistinctColors() {
        val red = 0xffff0000.toInt()
        val blue = 0xff0000ff.toInt()
        assertEquals(listOf(red,blue),photoSeeds(intArrayOf(red-0x10000,blue,red,red)))
        assertEquals(6,photoSeeds(IntArray(8) { (it and 1)*255 + (it and 2)*32640 + (it and 4)*4177920 }).size)
    }
}

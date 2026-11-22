/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.yasvara

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ComponentInfo
import android.content.pm.PackageItemInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.util.Log
import com.android.launcher3.icons.PreShapedIcon
import java.util.Calendar
import kotlin.math.roundToInt
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * An installed icon pack in the de-facto ADW/Nova format. Only its resources
 * are read: `appfilter.xml` (from `res/xml` or `assets`) maps components to drawables, gives
 * day-of-month calendar icons, and the back, mask, overlay and scale that dress apps the pack
 * does not draw. No code is ever loaded from the pack.
 */
class YasIconPack private constructor(
    val packageName: String,
    val versionCode: Long,
    private val res: Resources,
    private val icons: Map<ComponentName, String>,
    private val iconsByPackage: Map<String, String>,
    private val calendars: Map<ComponentName, String>,
    private val backs: List<String>,
    private val mask: String?,
    private val upon: String?,
    private val scale: Float,
) {
    /** Identifies this pack and version, so cached icons of another are never reused. */
    val code: String = "pack:$packageName@$versionCode"

    /** Whether this is still the installed version of the pack. */
    fun isCurrent(context: Context): Boolean =
        try {
            context.packageManager.getPackageInfo(packageName, 0).longVersionCode == versionCode
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }

    /**
     * The icon for [info]: the pack's own, else [original] dressed in the pack's back, mask and
     * overlay, else [original] as it is.
     */
    fun iconFor(info: PackageItemInfo, density: Int, original: Drawable?): Drawable? {
        val component = (info as? ComponentInfo)?.let { ComponentName(it.packageName, it.name) }
        val name =
            component?.let { calendars[it]?.let { prefix -> prefix + today() } ?: icons[it] }
                ?: iconsByPackage[info.packageName]
        name?.let { drawable(it, density) }?.let { return preShaped(it) }
        if (original == null || (backs.isEmpty() && mask == null && upon == null)) return original
        return dress(original, component?.hashCode() ?: info.packageName.hashCode(), density)
    }

    private fun drawable(name: String, density: Int): Drawable? {
        val id = res.getIdentifier(name, "drawable", packageName)
        if (id == 0) return null
        return try {
            res.getDrawableForDensity(id, density, null)
        } catch (e: Resources.NotFoundException) {
            Log.w(TAG, "$packageName lists $name but has no such drawable")
            null
        }
    }

    /** The pack's back, the app's icon scaled onto it and cut by the mask, then the overlay. */
    private fun dress(original: Drawable, seed: Int, density: Int): Drawable {
        val back = backs.takeIf { it.isNotEmpty() }?.let { drawable(it[Math.floorMod(seed, it.size)], density) }
        val size =
            listOfNotNull(back, original).maxOf { maxOf(it.intrinsicWidth, it.intrinsicHeight) }
                .coerceIn(MIN_SIZE, MAX_SIZE)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val inset = ((size - size * scale) / 2).roundToInt()
        original.setBounds(inset, inset, size - inset, size - inset)
        original.draw(canvas)
        mask?.let { drawable(it, density) }?.let { cut ->
            // Where the mask is opaque, the icon is cut away.
            canvas.saveLayer(null, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
            cut.setBounds(0, 0, size, size)
            cut.draw(canvas)
            canvas.restore()
        }
        back?.let {
            canvas.saveLayer(null, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OVER) })
            it.setBounds(0, 0, size, size)
            it.draw(canvas)
            canvas.restore()
        }
        upon?.let { drawable(it, density) }?.let {
            it.setBounds(0, 0, size, size)
            it.draw(canvas)
        }
        return preShaped(BitmapDrawable(res, bitmap))
    }

    /** An adaptive pack icon takes the shape like any other; anything else keeps its own. */
    private fun preShaped(icon: Drawable): Drawable =
        if (icon is AdaptiveIconDrawable) icon else PackIcon(icon)

    private class PackIcon(icon: Drawable) : DrawableWrapper(icon), PreShapedIcon

    companion object {
        private const val TAG = "YasIconPack"
        private const val MIN_SIZE = 48
        private const val MAX_SIZE = 512

        /** The de-facto intents icon packs answer to. */
        private val ACTIONS = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME")

        /** Installed icon packs: package name to label, sorted by label. */
        fun installed(context: Context): List<Pair<String, CharSequence>> {
            val pm = context.packageManager
            return ACTIONS.flatMap { action ->
                    pm.queryIntentActivities(Intent(action), PackageManager.GET_META_DATA)
                }
                .distinctBy { it.activityInfo.packageName }
                .map { it.activityInfo.packageName to it.loadLabel(pm) }
                .sortedBy { it.second.toString().lowercase() }
        }

        /** Reads [packageName]'s pack, or null when it is not installed or has no filter. */
        fun load(context: Context, packageName: String): YasIconPack? =
            try {
                val pm = context.packageManager
                val versionCode = pm.getPackageInfo(packageName, 0).longVersionCode
                // Resources only: never CONTEXT_INCLUDE_CODE.
                val res = context.createPackageContext(packageName, 0).resources
                parse(packageName, versionCode, res)
            } catch (e: PackageManager.NameNotFoundException) {
                Log.w(TAG, "Icon pack $packageName is not installed")
                null
            } catch (e: Exception) {
                Log.e(TAG, "Could not read icon pack $packageName", e)
                null
            }

        private fun parse(packageName: String, versionCode: Long, res: Resources): YasIconPack? {
            val parser = openFilter(packageName, res) ?: run {
                Log.w(TAG, "$packageName has no appfilter.xml")
                return null
            }
            val icons = HashMap<ComponentName, String>()
            val iconsByPackage = HashMap<String, String>()
            val calendars = HashMap<ComponentName, String>()
            val backs = ArrayList<String>()
            var mask: String? = null
            var upon: String? = null
            var scale = 1f
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                when (parser.name) {
                    "item" -> {
                        val component = component(parser.getAttributeValue(null, "component"))
                        val drawable = parser.getAttributeValue(null, "drawable")
                        if (component != null && !drawable.isNullOrEmpty()) {
                            icons.putIfAbsent(component, drawable)
                            iconsByPackage.putIfAbsent(component.packageName, drawable)
                        }
                    }
                    "calendar" -> {
                        val component = component(parser.getAttributeValue(null, "component"))
                        val prefix = parser.getAttributeValue(null, "prefix")
                        if (component != null && !prefix.isNullOrEmpty()) calendars[component] = prefix
                    }
                    "iconback" ->
                        for (i in 0 until parser.attributeCount) {
                            if (parser.getAttributeName(i).startsWith("img")) {
                                backs += parser.getAttributeValue(i)
                            }
                        }
                    "iconmask" -> mask = parser.getAttributeValue(null, "img1")
                    "iconupon" -> upon = parser.getAttributeValue(null, "img1")
                    "scale" ->
                        scale =
                            parser.getAttributeValue(null, "factor")?.toFloatOrNull()
                                ?.takeIf { it in 0.1f..1f } ?: 1f
                }
            }
            return YasIconPack(
                packageName, versionCode, res, icons, iconsByPackage, calendars, backs,
                mask, upon, scale,
            )
        }

        private fun openFilter(packageName: String, res: Resources): XmlPullParser? {
            val id = res.getIdentifier("appfilter", "xml", packageName)
            if (id != 0) return res.getXml(id)
            return try {
                XmlPullParserFactory.newInstance().newPullParser().apply {
                    setInput(res.assets.open("appfilter.xml"), "UTF-8")
                }
            } catch (e: java.io.IOException) {
                null
            }
        }

        /** `ComponentInfo{pkg/cls}` as packs write it. */
        private fun component(raw: String?): ComponentName? {
            val inner = raw?.substringAfter('{', "")?.substringBefore('}') ?: return null
            return ComponentName.unflattenFromString(inner)
        }

        private fun today(): Int = Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
    }
}

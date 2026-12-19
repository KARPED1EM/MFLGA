package com.mflga.detector

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast

internal object BrandHeader {
    @JvmStatic
    fun inflate(activity: Activity, parent: ViewGroup): View {
        val view = activity.layoutInflater.inflate(R.layout.brand_header, parent, false)
        val author = activity.getString(R.string.author)
        val build = activity.getString(if (BuildConfig.DEBUG) R.string.debug_build else R.string.release_build)
        val displayVersion = if (BuildConfig.DEBUG) BuildConfig.MFLGA_GIT_HASH else "v${BuildConfig.VERSION_NAME}"
        val version = activity.getString(R.string.version, displayVersion, build, author)
        view.requireViewById<TextView>(R.id.version).text = version
        val profile = "https://github.com/$author"
        view.requireViewById<View>(R.id.author).apply {
            contentDescription = listOf(activity.getString(R.string.app_name), version,
                activity.getString(R.string.author_profile, author)).joinToString(", ")
            setOnClickListener { open(activity, profile) }
        }
        view.requireViewById<View>(R.id.repository).setOnClickListener { open(activity, "$profile/MFLGA") }
        return view
    }

    private fun open(activity: Activity, url: String) {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.no_browser, Toast.LENGTH_LONG).show()
        }
    }
}

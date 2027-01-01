package com.gregmking.modemade.search

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

private const val VOICE = "com.gregmking.modemade.voice"
/** Of its releases, as SHA-256. Certificates are public. */
private val certificate = "021b7ce768eca5fdf62474bcca5cbf332d5d4d45f7e91a572005af9d043de988".hexToByteArray()

/** The part of Modemade Voice that writes down what Search hears. Null unless it is installed and has its own key: it hides that part until then. */
internal fun Context.voiceApp(): ComponentName? = listOf("", ".material.debug", ".nothing.debug", ".oneui.debug").firstNotNullOfOrNull { kind ->
    val name = ComponentName(VOICE + kind, "$VOICE.SearchRecognizer")
    try {
        packageManager.getServiceInfo(name, PackageManager.ComponentInfoFlags.of(0))
        name.takeIf { isGenuine(it.packageName) }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}

/** Any app can call itself Voice, and this one gets to hear what someone says. The second check is for builds made on one computer. */
private fun Context.isGenuine(name: String) = packageManager.checkSignatures(packageName, name) == PackageManager.SIGNATURE_MATCH ||
    packageManager.hasSigningCertificate(name, certificate, PackageManager.CERT_INPUT_SHA256)

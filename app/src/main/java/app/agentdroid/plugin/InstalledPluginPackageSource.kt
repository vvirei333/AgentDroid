package app.agentdroid.plugin

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.security.MessageDigest

/** Reads package metadata and signing certificates through PackageManager. */
class InstalledPluginPackageSource(private val context: Context) : PluginPackageSource {

    override fun load(packageName: String): PluginPackage? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val info = try {
            context.packageManager.getPackageInfo(packageName, flags)
        } catch (e: PackageManager.NameNotFoundException) {
            return null
        }
        val appInfo = info.applicationInfo ?: return null
        val signers = signerDigests(info)
        if (signers.isEmpty()) return null
        @Suppress("DEPRECATION")
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
        return PluginPackage(
            packageName = packageName,
            versionName = info.versionName,
            versionCode = versionCode,
            apkPath = appInfo.sourceDir,
            signerDigests = signers,
            debuggable = (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
        )
    }

    private fun signerDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners ?: return emptySet()
        } else {
            @Suppress("DEPRECATION")
            info.signatures ?: return emptySet()
        }
        return runCatching {
            signatures.mapTo(mutableSetOf()) { signature -> fingerprint(signature) }
        }.getOrDefault(emptySet())
    }

    private fun fingerprint(signature: Signature): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
        val out = StringBuilder(hash.size * 2)
        hash.forEach { byte ->
            val value = byte.toInt() and 0xff
            out.append(HEX[value ushr 4]).append(HEX[value and 0x0f])
        }
        return out.toString()
    }

    private companion object {
        const val HEX = "0123456789abcdef"
    }
}

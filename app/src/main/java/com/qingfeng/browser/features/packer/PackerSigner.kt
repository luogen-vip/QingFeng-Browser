package com.qingfeng.browser.features.packer

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import java.io.File

data class SignResult(
    val verified: Boolean,
    val certSha256: String,
    val v1: Boolean,
    val v2: Boolean,
    val v3: Boolean,
)

internal object PackerSigner {

    fun sign(input: File, output: File, key: SigningKey, minSdk: Int = 24): SignResult {
        output.parentFile?.mkdirs()
        val signer = ApkSigner.SignerConfig.Builder(key.alias, key.privateKey, key.chain).build()
        ApkSigner.Builder(listOf(signer))
            .setInputApk(input)
            .setOutputApk(output)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .setMinSdkVersion(21)
            .setCreatedBy("QingFeng Packer")
            .setOtherSignersSignaturesPreserved(false)
            .build()
            .sign()

        val result = ApkVerifier.Builder(output)
            .setMinCheckedPlatformVersion(minSdk)
            .build()
            .verify()
        val certs = result.signerCertificates
        val sha = if (certs.isNotEmpty()) PackerKeystore.sha256(certs.first().encoded) else key.certSha256
        return SignResult(
            verified = result.isVerified,
            certSha256 = sha,
            v1 = result.isVerifiedUsingV1Scheme,
            v2 = result.isVerifiedUsingV2Scheme,
            v3 = result.isVerifiedUsingV3Scheme,
        )
    }
}

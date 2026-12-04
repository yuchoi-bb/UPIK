package com.yuchoi.upik.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.result.contract.ActivityResultContract

/**
 * Picks a photo with the phone's gallery app (Samsung Gallery when installed) instead of
 * the system photo picker, which shows Google Photos on many phones.
 * Launching throws ActivityNotFoundException when no gallery app handles ACTION_PICK.
 */
class PickImageFromGallery : ActivityResultContract<Unit, Uri?>() {

    override fun createIntent(context: Context, input: Unit): Intent {
        val pick = Intent(Intent.ACTION_PICK)
            .setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
        val samsung = Intent(pick).setPackage(SAMSUNG_GALLERY)
        return if (samsung.resolveActivity(context.packageManager) != null) samsung else pick
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null

    companion object {
        /** Must also be listed under <queries> in AndroidManifest.xml. */
        const val SAMSUNG_GALLERY = "com.sec.android.gallery3d"
    }
}

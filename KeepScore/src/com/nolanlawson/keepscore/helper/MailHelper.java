package com.nolanlawson.keepscore.helper;

import java.io.File;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.core.content.FileProvider;

import com.nolanlawson.keepscore.R;

/**
 * Helper class for sending stuff through email.
 * @author nolan
 *
 */
public class MailHelper {

    /**
     * Ask a mail app to send this file as an attachment.
     * @param context
     * @param file
     * @param mimeType
     * @param subject
     * @param body
     */
    public static void sendAsAttachment(Context context, File file, String mimeType, String subject, String body) {
        Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".files", file);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(mimeType);
        
        intent.putExtra(Intent.EXTRA_SUBJECT, subject);
        intent.putExtra(Intent.EXTRA_TEXT, body);
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        
        intent.setClipData(ClipData.newRawUri(file.getName(), uri));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            ToastHelper.showLong(context, R.string.toast_share_error_no_app);
        }
    }
}

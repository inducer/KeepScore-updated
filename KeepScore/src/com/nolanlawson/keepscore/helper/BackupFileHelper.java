package com.nolanlawson.keepscore.helper;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.TextUtils;

import com.nolanlawson.keepscore.R;
import com.nolanlawson.keepscore.db.Game;
import com.nolanlawson.keepscore.db.PlayerScore;
import com.nolanlawson.keepscore.util.CSVUtil;
import com.nolanlawson.keepscore.util.CollectionUtil;
import com.nolanlawson.keepscore.util.CollectionUtil.Function;
import com.nolanlawson.keepscore.util.Functions;

public class BackupFileHelper {

    private static final int BUFFER = 0x1000; // 4K

    
    // apparently this is a good format for Excel/LibreOffice
    private static final DateFormat CSV_DATE_FORMAT = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
    
    /**
     * 
     * Format to save the backups file in.
     * 
     * Gzip is used to save space.
     * 
     * XML is used because Gmail doesn't let you open zipped files from within the app.
     * @author nolan
     *
     */
    public static enum Format {
        XML, GZIP;
    }
    
    private static File automaticBackupDirectory(Context context) {
        return new File(context.getNoBackupFilesDir(), "automatic-backups");
    }

    public static File[] listAutomaticBackups(Context context) {
        File[] files = automaticBackupDirectory(context).listFiles(
                (dir, name) -> name.endsWith(".xml.gz"));
        return files != null ? files : new File[0];
    }

    public static void saveAutomaticBackup(Context context, String filename, String xmlData)
            throws IOException {
        File directory = automaticBackupDirectory(context);
        ensureDirectory(directory);
        File temp = File.createTempFile("backup-", ".tmp", directory);
        try {
            writeBackup(new FileOutputStream(temp), Format.GZIP, xmlData);
            if (!temp.renameTo(new File(directory, filename))) {
                throw new IOException("Couldn't publish automatic backup");
            }
        } finally {
            temp.delete();
        }
    }

    public static File createAttachment(Context context, String filename) throws IOException {
        // Never overwrite a file whose URI may still be granted to a previous recipient.
        File directory = new File(new File(context.getCacheDir(), "attachments"),
                UUID.randomUUID().toString());
        ensureDirectory(directory);
        return new File(directory, filename);
    }

    private static void ensureDirectory(File directory) throws IOException {
        if (!directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Couldn't create " + directory);
        }
    }

    public static String displayName(ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[] { OpenableColumns.DISPLAY_NAME },
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                return column >= 0 ? cursor.getString(column) : null;
            }
        } catch (RuntimeException ignored) {
            // Some document providers don't supply metadata.
        }
        return null;
    }

    public static BufferedReader openBackup(ContentResolver resolver, Uri uri) throws IOException {
        InputStream raw = resolver.openInputStream(uri);
        if (raw == null) {
            throw new IOException("Couldn't open backup");
        }
        BufferedInputStream input = new BufferedInputStream(raw, BUFFER);
        try {
            // Document URIs and display names aren't always reliable file extensions.
            input.mark(2);
            boolean gzip = input.read() == 0x1f && input.read() == 0x8b;
            input.reset();
            InputStream decoded = gzip ? new GZIPInputStream(input) : input;
            return new BufferedReader(new InputStreamReader(decoded, StandardCharsets.UTF_8), BUFFER);
        } catch (IOException e) {
            input.close();
            throw e;
        }
    }

    public static String readBackup(ContentResolver resolver, Uri uri) throws IOException {
        try (BufferedReader reader = openBackup(resolver, uri)) {
            StringBuilder xml = new StringBuilder();
            char[] buffer = new char[BUFFER];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                xml.append(buffer, 0, count);
            }
            return xml.toString();
        }
    }

    /** Write a CSV attachment containing games and scores. */
    public static void saveSpreadsheet(File file, List<Game> games, final Context context)
            throws IOException {

        // get all the unique player names so we can put them on the X axis
        SortedSet<String> playerNames = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        
        // special value for players whose names weren't specified
        for (Game game : games) {
            for (PlayerScore playerScore : game.getPlayerScores()) {
                playerNames.add(playerScore.toDisplayName(context).toString());
            }
        }
        
        // sort by start date descending
        List<Game> sortedGames = new ArrayList<Game>(games);
        Collections.sort(sortedGames, new Comparator<Game>() {

            @Override
            public int compare(Game lhs, Game rhs) {
                return Long.valueOf(rhs.getDateStarted()).compareTo(lhs.getDateStarted());
            }
        });
        
        try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                new FileOutputStream(file), StandardCharsets.UTF_8))) {
            // write the column names
            List<String> columnNames = new ArrayList<String>(Arrays.asList(context.getResources().getStringArray(
                    R.array.share_spreadsheet_column_names)));

            columnNames.addAll(playerNames);
            writer.write(CSVUtil.convertToLine(columnNames));
            
            // write each game as a line in the CSV
            for (Game game : sortedGames) {
                List<String> entries = new ArrayList<String>();
                
                // date started
                entries.add(CSV_DATE_FORMAT.format(new Date(game.getDateStarted())));
                // date saved
                entries.add(CSV_DATE_FORMAT.format(new Date(game.getDateSaved())));
                // play time, using duration format HH:MM:SS
                long duration = (game.getDateSaved() - game.getDateStarted()) / 1000;
                entries.add(String.format("%02d:%02d:%02d", duration / 3600, (duration % 3600) / 60, duration % 60));
                // num players
                entries.add(Integer.toString(game.getPlayerScores().size()));
                // num rounds
                entries.add(Integer.toString(
                        CollectionUtil.max(game.getPlayerScores(), Functions.PLAYER_SCORE_TO_HISTORY_SIZE)));
                // game name
                entries.add(game.getName());
                
                Function<PlayerScore,String> playerScoreToName = new Function<PlayerScore, String>(){

                    @Override
                    public String apply(PlayerScore obj) {
                        return obj.toDisplayName(context).toString();
                    }
                };
                
                // player(s) with max
                entries.add(TextUtils.join(", ", CollectionUtil.transform(
                        CollectionUtil.maxWithTies(game.getPlayerScores(), Functions.PLAYER_SCORE_TO_SCORE),
                        playerScoreToName)));
                // player(s) with min
                entries.add(TextUtils.join(", ", CollectionUtil.transform(
                        CollectionUtil.minWithTies(game.getPlayerScores(), Functions.PLAYER_SCORE_TO_SCORE),
                        playerScoreToName)));
                
                // rest of columns are just all the player names, so add blank for irrelevant players
                // or the score for the actual players
                Map<String, Long> playerScoreLookup = new HashMap<String, Long>();
                for (PlayerScore playerScore : game.getPlayerScores()) {
                    playerScoreLookup.put(playerScore.toDisplayName(context).toString(), playerScore.getScore());
                }

                for (String playerName : playerNames) {
                    Long score = playerScoreLookup.get(playerName);
                    entries.add(score != null ? Long.toString(score) : null);
                }
                writer.write(CSVUtil.convertToLine(entries));
            }
        }
    }

    public static void writeBackup(OutputStream stream, Format format, String xmlData)
            throws IOException {
        if (stream == null) {
            throw new IOException("Couldn't open backup for writing");
        }
        try (OutputStream buffered = new BufferedOutputStream(stream, BUFFER);
             OutputStream encoded = format == Format.GZIP ? new GZIPOutputStream(buffered) : buffered;
             OutputStreamWriter writer = new OutputStreamWriter(encoded, StandardCharsets.UTF_8)) {
            writer.write(xmlData);
        }
    }

    public static String createSpreadsheetFilename() {
        return createFilename("spreadsheet-", ".csv");
    }
    
    public static String createBackupFilename(Format format) {
        return createFilename("games-", (format == Format.GZIP ? ".xml.gz" : ".xml"));
    }
    
    /**
     * Create a simple filename from the current date.
     * @param prefix
     * @param suffix
     * @return
     */
    private static String createFilename(String prefix, String suffix) {
        Date date = new Date();
        GregorianCalendar calendar = new GregorianCalendar();
        calendar.setTime(date);

        DecimalFormat twoDigitDecimalFormat = new DecimalFormat("00");
        DecimalFormat fourDigitDecimalFormat = new DecimalFormat("0000");

        String year = fourDigitDecimalFormat.format(calendar.get(Calendar.YEAR));
        String month = twoDigitDecimalFormat.format(calendar.get(Calendar.MONTH) + 1);
        String day = twoDigitDecimalFormat.format(calendar.get(Calendar.DAY_OF_MONTH));
        String hour = twoDigitDecimalFormat.format(calendar.get(Calendar.HOUR_OF_DAY));
        String minute = twoDigitDecimalFormat.format(calendar.get(Calendar.MINUTE));
        String second = twoDigitDecimalFormat.format(calendar.get(Calendar.SECOND));

        StringBuilder stringBuilder = new StringBuilder(prefix);

        stringBuilder.append(year).append(month).append(day).append(hour).append(minute).append(second);

        stringBuilder.append(suffix);

        return stringBuilder.toString();
    }
}

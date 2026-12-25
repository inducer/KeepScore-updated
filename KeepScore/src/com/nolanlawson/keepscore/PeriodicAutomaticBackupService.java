package com.nolanlawson.keepscore;

import java.util.Calendar;
import java.util.List;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.AsyncTask;

import com.nolanlawson.keepscore.db.Game;
import com.nolanlawson.keepscore.db.GameDBHelper;
import com.nolanlawson.keepscore.helper.SdcardHelper;
import com.nolanlawson.keepscore.helper.SdcardHelper.Format;
import com.nolanlawson.keepscore.helper.SdcardHelper.Location;
import com.nolanlawson.keepscore.serialization.GamesBackup;
import com.nolanlawson.keepscore.serialization.GamesBackupSerializer;
import com.nolanlawson.keepscore.util.UtilLogger;

/**
 * Task to run occasionally in order to automatically back up saved games to an
 * XML file.
 * 
 * @author nolan
 * 
 */
public class PeriodicAutomaticBackupService extends JobService {

    private static final UtilLogger log = new UtilLogger(PeriodicAutomaticBackupService.class);
    private static final int JOB_ID = 458010910;
    private AsyncTask<Void, Void, Void> backupTask;

    static void schedule(Context context) {
        // Request one backup after the current game is likely to have been saved.
        Calendar tomorrow = Calendar.getInstance();
        long now = tomorrow.getTimeInMillis();
        tomorrow.add(Calendar.DAY_OF_YEAR, 1);
        tomorrow.set(Calendar.HOUR_OF_DAY, 4);
        tomorrow.set(Calendar.MINUTE, 0);
        tomorrow.set(Calendar.SECOND, 0);
        tomorrow.set(Calendar.MILLISECOND, 0);

        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, PeriodicAutomaticBackupService.class))
                .setMinimumLatency(tomorrow.getTimeInMillis() - now)
                .build();
        if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) {
            log.w("Couldn't schedule the automatic backup");
        }
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        backupTask = new AsyncTask<Void, Void, Void>() {
            @Override
            protected Void doInBackground(Void... ignored) {
                try {
                    backUpGames();
                } catch (RuntimeException e) {
                    log.e(e, "Couldn't create the automatic backup");
                }
                return null;
            }

            @Override
            protected void onPostExecute(Void ignored) {
                backupTask = null;
                jobFinished(params, false);
            }
        }.execute();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (backupTask != null) {
            backupTask.cancel(false);
            backupTask = null;
        }
        return true;
    }

    private void backUpGames() {
        String filename = SdcardHelper.createBackupFilename(Format.GZIP);
        GameDBHelper dbHelper =  null;
        try {
            dbHelper = new GameDBHelper(this);
            List<Game> games = dbHelper.findAllGames();
            
            log.i("Beginning periodic automatic backup of %d saved KeepScore games...", games.size());
            
            GamesBackup gamesBackup = new GamesBackup();
            
            gamesBackup.setVersion(GamesBackupSerializer.CURRENT_VERSION);
            gamesBackup.setDateSaved(System.currentTimeMillis());
            gamesBackup.setGameCount(games.size());
            gamesBackup.setAutomatic(true);
            gamesBackup.setFilename(filename);
            gamesBackup.setGames(games);
            
            String xmlData = GamesBackupSerializer.serialize(gamesBackup);
            if (SdcardHelper.save(filename, Format.GZIP, Location.Backups, xmlData)) {
                log.i("KeepScore backed up %d games to \"%s\".", games.size(), filename);
            }
        } finally {
            if (dbHelper != null) {
                dbHelper.close();
            }
        }
    }

    
}

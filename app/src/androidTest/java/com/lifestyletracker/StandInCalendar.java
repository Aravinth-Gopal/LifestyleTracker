package com.lifestyletracker;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.CalendarContract;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Shows what a calendar app would receive. In Java, because it runs in the test package, which has no Kotlin library of its own. */
public class StandInCalendar extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = getIntent();
        boolean allDay = i.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false);
        SimpleDateFormat f = new SimpleDateFormat(allDay ? "EEE d MMM yyyy" : "EEE d MMM yyyy HH:mm", Locale.ENGLISH);
        // Android's own calendar reads whole days in world time.
        if (allDay) f.setTimeZone(TimeZone.getTimeZone("UTC"));
        TextView t = new TextView(this);
        t.setTextSize(20);
        t.setText("Title: " + i.getStringExtra(CalendarContract.Events.TITLE)
            + "\nFrom: " + f.format(new Date(i.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0)))
            + "\nTo: " + f.format(new Date(i.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, 0)))
            + "\nWhole day: " + allDay + "\nRepeats: " + i.getStringExtra(CalendarContract.Events.RRULE));
        Button save = new Button(this);
        save.setText("Save event");
        save.setOnClickListener(v -> finish());
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(60, 300, 60, 60);
        l.addView(t); l.addView(save);
        setContentView(l);
    }
}

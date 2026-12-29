package io.github.lortegatorben.firetvhome;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

/** Lists where the data comes from. */
public final class InfoActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setGravity(Gravity.CENTER);
        text.setTextSize(22);
        text.setText("Weather for " + getString(R.string.place)
                + "\nWeather data by Open-Meteo.com\nStock prices from Yahoo Finance\nHeadlines from " + getString(R.string.news_source) + "\nSports scores from ESPN\nInternet checks use Cloudflare and Google\nOn this day from Wikipedia (CC BY-SA)");
        setContentView(text);
    }
}

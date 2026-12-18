package com.example.mygame;

import android.os.Bundle;
import android.widget.FrameLayout;
import androidx.appcompat.app.AppCompatActivity;

public class GameActivity extends AppCompatActivity {
    private GameView gameView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_game);
        FrameLayout container = findViewById(R.id.game_container);
        gameView = new GameView(this);
        container.addView(gameView);
    }

    @Override protected void onPause() {
        super.onPause();
        if (gameView != null) gameView.pause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (gameView != null) gameView.resume();
    }
}

package com.underdog.underdog

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.underdog.underdog.databinding.ActivitySplashBinding

class SplashActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySplashBinding
    private lateinit var auth: FirebaseAuth

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        auth = FirebaseAuth.getInstance()
        if (auth.currentUser == null) {
            auth.signInAnonymously()
        }

        Handler(Looper.getMainLooper()).postDelayed({
            val prefs = getSharedPreferences("UnderDoGPrefs", Context.MODE_PRIVATE)
            val isSetupCompleted = prefs.getBoolean("IS_SETUP_COMPLETED", false)

            if (!isSetupCompleted) {
                val intent = Intent(this, SubjectSetupActivity::class.java)
                startActivity(intent)
            } else {
                val intent = Intent(this, MainActivity::class.java)
                startActivity(intent)
            }
            finish()
        }, 1200)
    }
}

package com.lj.nce

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.lj.nce.ui.NceRoot
import com.lj.nce.ui.theme.NewConceptEnglishTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as NceApp).container
        setContent {
            NewConceptEnglishTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    NceRoot(container)
                }
            }
        }
    }
}

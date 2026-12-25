package com.exemplo.meuapp;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
    private int contador = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout tela = new LinearLayout(this);
        tela.setOrientation(LinearLayout.VERTICAL);
        tela.setGravity(Gravity.CENTER);
        tela.setBackgroundColor(Color.rgb(11, 11, 12));
        tela.setPadding(64, 64, 64, 64);

        TextView titulo = new TextView(this);
        titulo.setText("Meu App");
        titulo.setTextColor(Color.rgb(255, 122, 0));
        titulo.setTextSize(32);
        titulo.setGravity(Gravity.CENTER);
        tela.addView(titulo);

        TextView texto = new TextView(this);
        texto.setText("Compilado no celular com o ALFORGE.\nToques: 0");
        texto.setTextColor(Color.WHITE);
        texto.setTextSize(18);
        texto.setGravity(Gravity.CENTER);
        texto.setPadding(0, 48, 0, 48);
        tela.addView(texto);

        Button botao = new Button(this);
        botao.setText("TOCAR");
        botao.setOnClickListener(v -> {
            contador++;
            texto.setText("Compilado no celular com o ALFORGE.\nToques: " + contador);
        });
        tela.addView(botao);

        setContentView(tela);
    }
}

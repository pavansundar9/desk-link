package com.example.desklink;

import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.desklink.net.DeskLinkClient;

import java.util.regex.Pattern;

import okhttp3.Call;

public class MainActivity extends AppCompatActivity {

    private static final Pattern ADDRESS = Pattern.compile("^[A-Za-z0-9.-]+(:\\d{1,5})?$");
    private static final String DEFAULT_PORT = "8765";

    private final DeskLinkClient client = new DeskLinkClient();
    private EditText hostInput;
    private Button connectButton;
    private TextView statusText;
    private Call pendingCall;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        hostInput = findViewById(R.id.hostInput);
        connectButton = findViewById(R.id.connectButton);
        statusText = findViewById(R.id.statusText);
        connectButton.setOnClickListener(v -> connect());
    }

    private void connect() {
        String input = hostInput.getText().toString().trim();
        if (!ADDRESS.matcher(input).matches()) {
            statusText.setText("Enter the PC address, like 192.168.1.20:8765");
            return;
        }
        String hostAndPort = input.contains(":") ? input : input + ":" + DEFAULT_PORT;

        setBusy(true);
        pendingCall = client.fetchInfo(hostAndPort, new DeskLinkClient.InfoCallback() {
            @Override
            public void onSuccess(DeskLinkClient.ServerInfo info) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setBusy(false);
                    statusText.setText("Connected to " + info.name
                            + " (protocol v" + info.protocolVersion + ")");
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setBusy(false);
                    statusText.setText(message);
                });
            }
        });
        if (pendingCall == null) {
            setBusy(false);
        }
    }

    private void setBusy(boolean busy) {
        connectButton.setEnabled(!busy);
        if (busy) {
            statusText.setText("Connecting...");
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (pendingCall != null) {
            pendingCall.cancel();
        }
    }
}
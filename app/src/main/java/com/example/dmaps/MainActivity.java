package com.example.dmaps;

import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.example.maps.R;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.PolylineOptions;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class MainActivity extends AppCompatActivity implements OnMapReadyCallback {

    private GoogleMap mMap;
    private static final String TAG = "ORS";
    private static final String ORS_API_KEY = "eyJvcmciOiI1YjNjZTM1OTc4NTExMTAwMDFjZjYyNDgiLCJpZCI6ImMxMTk4OGY1ODQxYTQwODE4NjEzMjFkN2Q1NThjOTRlIiwiaCI6Im11cm11cjY0In0=";
    private final List<LatLng> points = new ArrayList<>();
    private LinearLayout routeDetailsBox;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        routeDetailsBox = findViewById(R.id.routeDetailsBox);

        SupportMapFragment mapFragment = (SupportMapFragment) getSupportFragmentManager()
                .findFragmentById(R.id.map);

        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }
    }

    @Override
    public void onMapReady(@NonNull GoogleMap googleMap) {
        mMap = googleMap;
        mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(7.0647, 125.6088), 10));

        Toast.makeText(this, "Tap two points to get routes", Toast.LENGTH_SHORT).show();

        mMap.setOnMapClickListener(latLng -> {
            if (points.size() < 2) {
                points.add(latLng);
                mMap.addMarker(new MarkerOptions()
                        .position(latLng)
                        .title(points.size() == 1 ? "Start" : "Destination"));
            }

            if (points.size() == 2) {
                LatLng start = points.get(0);
                LatLng end = points.get(1);
                fetchAlternativeRoutes(start, end);
            }

            // Reset if user taps more than twice
            if (points.size() > 2) {
                mMap.clear();
                routeDetailsBox.removeAllViews();
                points.clear();
                points.add(latLng);
                mMap.addMarker(new MarkerOptions().position(latLng).title("Start"));
                Toast.makeText(this, "Select a destination", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void fetchAlternativeRoutes(LatLng start, LatLng end) {
        new Thread(() -> {
            try {
                URL url = new URL("https://api.openrouteservice.org/v2/directions/driving-car/geojson");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Authorization", ORS_API_KEY);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);

                JSONObject requestBody = new JSONObject();
                JSONArray coordinates = new JSONArray();

                JSONArray startCoord = new JSONArray();
                startCoord.put(start.longitude);
                startCoord.put(start.latitude);

                JSONArray endCoord = new JSONArray();
                endCoord.put(end.longitude);
                endCoord.put(end.latitude);

                coordinates.put(startCoord);
                coordinates.put(endCoord);

                requestBody.put("coordinates", coordinates);
                requestBody.put("alternative_routes", new JSONObject()
                        .put("share_factor", 0.6)
                        .put("target_count", 3)
                        .put("weight_factor", 1.4));

                OutputStream os = conn.getOutputStream();
                os.write(requestBody.toString().getBytes());
                os.flush();
                os.close();

                if (conn.getResponseCode() == 200) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    reader.close();
                    parseAndDisplayRoutes(sb.toString());
                } else {
                    Log.e(TAG, "Error response: " + conn.getResponseCode());
                    runOnUiThread(() -> Toast.makeText(this, "Failed to get routes", Toast.LENGTH_SHORT).show());
                }

                conn.disconnect();
            } catch (Exception e) {
                Log.e(TAG, "Error fetching routes", e);
                runOnUiThread(() -> Toast.makeText(this, "Error connecting to ORS", Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void parseAndDisplayRoutes(String jsonResponse) {
        runOnUiThread(() -> {
            try {
                JSONObject json = new JSONObject(jsonResponse);
                JSONArray features = json.getJSONArray("features");
                int[] colors = {Color.BLUE, Color.RED, Color.GREEN};

                // Clear previous routes & box
                mMap.clear();
                routeDetailsBox.removeAllViews();

                // Re-add markers
                mMap.addMarker(new MarkerOptions().position(points.get(0)).title("Start"));
                mMap.addMarker(new MarkerOptions().position(points.get(1)).title("Destination"));

                // Extract route info for sorting
                List<RouteData> routeList = new ArrayList<>();

                for (int i = 0; i < features.length(); i++) {
                    JSONObject feature = features.getJSONObject(i);
                    JSONObject geometry = feature.getJSONObject("geometry");
                    JSONArray coordinates = geometry.getJSONArray("coordinates");

                    JSONObject summary = feature.getJSONObject("properties").getJSONObject("summary");
                    double distance = summary.getDouble("distance");
                    double duration = summary.getDouble("duration");

                    routeList.add(new RouteData(coordinates, distance, duration));
                }

                // Sort routes shortest → longest
                Collections.sort(routeList, Comparator.comparingDouble(r -> r.distance));

                // Display sorted routes
                for (int i = 0; i < routeList.size(); i++) {
                    RouteData route = routeList.get(i);

                    PolylineOptions lineOptions = new PolylineOptions().width(8).color(colors[i % colors.length]);
                    for (int j = 0; j < route.coordinates.length(); j++) {
                        JSONArray coord = route.coordinates.getJSONArray(j);
                        lineOptions.add(new LatLng(coord.getDouble(1), coord.getDouble(0)));
                    }
                    mMap.addPolyline(lineOptions);

                    // Add info box entry
                    addRouteInfoBox(i + 1, route.distance, route.duration);
                }

            } catch (JSONException e) {
                Log.e(TAG, "JSON Parsing error", e);
                Toast.makeText(this, "Error parsing route data", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void addRouteInfoBox(int index, double distanceMeters, double durationSeconds) {
        double distanceKm = distanceMeters / 1000;
        double durationMin = durationSeconds / 60;

        TextView textView = new TextView(this);
        textView.setText(String.format("Route %d: %.2f km  |  %.1f mins", index, distanceKm, durationMin));
        textView.setPadding(16, 8, 16, 8);
        textView.setTextSize(16);
        textView.setTextColor(Color.BLACK);

        if (index == 1)
            textView.setBackgroundColor(Color.parseColor("#B2FF59")); // light green (shortest)
        else if (index == 2)
            textView.setBackgroundColor(Color.parseColor("#FFF59D")); // yellow
        else
            textView.setBackgroundColor(Color.parseColor("#FFAB91")); // light red (longest)

        routeDetailsBox.addView(textView);
    }

    // Helper class for sorting
    static class RouteData {
        JSONArray coordinates;
        double distance;
        double duration;

        RouteData(JSONArray coordinates, double distance, double duration) {
            this.coordinates = coordinates;
            this.distance = distance;
            this.duration = duration;
        }
    }
}

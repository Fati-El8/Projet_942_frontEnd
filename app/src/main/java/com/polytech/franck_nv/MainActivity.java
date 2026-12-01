package com.polytech.franck_nv;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class MainActivity extends AppCompatActivity {

    private static final int REQUEST_IMAGE_CAPTURE = 1;
    private static final int REQUEST_VIDEO_CAPTURE = 2;

    private static final int REQUIRED_PHOTOS = 10;   // doit correspondre au serveur (/register)
    private static final int MAX_SIDE = 1280;        // réduction des photos avant envoi
    private static final int VIDEO_MAX_SECONDS = 15; // durée max de la vidéo
    private static final int VIDEO_FRAMES = 40;      // nombre de frames extraites de la vidéo
    private static final int VIDEO_FRAME_SIDE = 960; // taille max des frames envoyées

    private static final int MODE_RECOGNIZE = 0;
    private static final int MODE_REGISTER = 1;

    private EditText etServer, etNom;
    private Button btnReconnaitre, btnEnregistrer, btnVideo;
    private ImageView ivApercu;
    private TextView tvResultat;

    // static : survivent à une rotation / recréation de l'activité
    private static int currentMode = MODE_RECOGNIZE;
    private static File currentPhotoFile = null;
    private static File currentVideoFile = null;
    private static final List<byte[]> registerPhotos = new ArrayList<>();

    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        etServer = findViewById(R.id.etServer);
        etNom = findViewById(R.id.etNom);
        btnReconnaitre = findViewById(R.id.btnReconnaitre);
        btnEnregistrer = findViewById(R.id.btnEnregistrer);
        btnVideo = findViewById(R.id.btnVideo);
        ivApercu = findViewById(R.id.ivApercu);
        tvResultat = findViewById(R.id.tvResultat);

        btnReconnaitre.setOnClickListener(v -> {
            currentMode = MODE_RECOGNIZE;
            launchCamera();
        });

        btnEnregistrer.setOnClickListener(v -> {
            if (etNom.getText().toString().trim().isEmpty()) {
                Toast.makeText(this, "Entrez un nom d'abord", Toast.LENGTH_SHORT).show();
                return;
            }
            if (currentMode != MODE_REGISTER) {   // nouvelle session d'enregistrement
                registerPhotos.clear();
            }
            currentMode = MODE_REGISTER;
            launchCamera();
        });

        // NOUVEAU : enrôlement / amélioration par vidéo
        btnVideo.setOnClickListener(v -> {
            if (etNom.getText().toString().trim().isEmpty()) {
                Toast.makeText(this, "Entrez un nom d'abord", Toast.LENGTH_SHORT).show();
                return;
            }
            launchVideo();
        });
    }

    // ---------------------------------------------------------------- Caméra (photo)

    private void launchCamera() {
        try {
            File dir = new File(getCacheDir(), "images");
            if (!dir.exists()) dir.mkdirs();
            currentPhotoFile = File.createTempFile("photo_", ".jpg", dir);
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", currentPhotoFile);

            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            intent.setClipData(ClipData.newRawUri("", uri));
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(intent, REQUEST_IMAGE_CAPTURE);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Aucune application caméra", Toast.LENGTH_SHORT).show();
        } catch (IOException e) {
            Toast.makeText(this, "Erreur fichier : " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ---------------------------------------------------------------- Caméra (vidéo)

    private void launchVideo() {
        try {
            File dir = new File(getCacheDir(), "images");   // même dossier que file_paths.xml
            if (!dir.exists()) dir.mkdirs();
            currentVideoFile = File.createTempFile("video_", ".mp4", dir);
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", currentVideoFile);

            Intent intent = new Intent(MediaStore.ACTION_VIDEO_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            intent.putExtra(MediaStore.EXTRA_DURATION_LIMIT, VIDEO_MAX_SECONDS);
            intent.putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 1);   // 1 = haute qualité
            intent.setClipData(ClipData.newRawUri("", uri));
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);

            tvResultat.setText("Filmez le visage ~" + VIDEO_MAX_SECONDS + " s : tournez lentement la tête, "
                    + "souriez, changez d'expression et de lumière.");
            startActivityForResult(intent, REQUEST_VIDEO_CAPTURE);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Aucune application vidéo", Toast.LENGTH_SHORT).show();
        } catch (IOException e) {
            Toast.makeText(this, "Erreur fichier : " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_IMAGE_CAPTURE) {
            if (resultCode == RESULT_OK && currentPhotoFile != null) {
                onPhotoTaken(currentPhotoFile);
            } else if (currentMode == MODE_REGISTER) {
                tvResultat.setText("Photo annulée.");
            }
        } else if (requestCode == REQUEST_VIDEO_CAPTURE) {
            if (resultCode == RESULT_OK && currentVideoFile != null && currentVideoFile.length() > 0) {
                onVideoTaken(currentVideoFile);
            } else {
                tvResultat.setText("Vidéo annulée.");
                if (currentVideoFile != null) currentVideoFile.delete();
            }
        }
    }

    // ---------------------------------------------------------------- Photo

    private void onPhotoTaken(File file) {
        Bitmap bmp = loadAndRotate(file);
        if (bmp == null) {
            tvResultat.setText("Impossible de lire la photo.");
            return;
        }
        ivApercu.setImageBitmap(bmp);
        byte[] jpeg = toJpeg(bmp);
        file.delete();

        if (currentMode == MODE_RECOGNIZE) {
            sendRecognize(jpeg);
        } else {
            registerPhotos.add(jpeg);
            int n = registerPhotos.size();
            if (n < REQUIRED_PHOTOS) {
                tvResultat.setText("Photo " + n + "/" + REQUIRED_PHOTOS
                        + " — rappuyez sur Enregistrer.");
            } else {
                sendRegister(etNom.getText().toString().trim(), new ArrayList<>(registerPhotos));
            }
        }
    }

    /** Décode en réduisant la taille ET applique la rotation EXIF. */
    private Bitmap loadAndRotate(File file) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);

        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE * 2) sample *= 2;

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        if (bmp == null) return null;

        float scale = (float) MAX_SIDE / Math.max(bmp.getWidth(), bmp.getHeight());
        Matrix m = new Matrix();
        if (scale < 1f) m.postScale(scale, scale);

        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            int o = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (o == ExifInterface.ORIENTATION_ROTATE_90) m.postRotate(90);
            else if (o == ExifInterface.ORIENTATION_ROTATE_180) m.postRotate(180);
            else if (o == ExifInterface.ORIENTATION_ROTATE_270) m.postRotate(270);
        } catch (IOException ignored) { }

        return Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
    }

    private byte[] toJpeg(Bitmap bmp) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out);
        return out.toByteArray();
    }

    // ---------------------------------------------------------------- Vidéo -> frames

    private void onVideoTaken(final File video) {
        tvResultat.setText("Extraction des images de la vidéo…");
        setButtonsEnabled(false);
        final String name = etNom.getText().toString().trim();

        new Thread(() -> {
            final List<byte[]> frames = extractFrames(video);
            video.delete();
            runOnUiThread(() -> {
                if (frames.size() < 8) {
                    setButtonsEnabled(true);
                    tvResultat.setText("Vidéo inexploitable (" + frames.size()
                            + " image(s) extraite(s)). Refilmez.");
                    return;
                }
                // aperçu : frame du milieu
                byte[] mid = frames.get(frames.size() / 2);
                ivApercu.setImageBitmap(BitmapFactory.decodeByteArray(mid, 0, mid.length));
                sendEnroll(name, frames);
            });
        }).start();
    }

    /** Extrait VIDEO_FRAMES images régulièrement espacées (en évitant le tout début et la fin). */
    private List<byte[]> extractFrames(File video) {
        List<byte[]> frames = new ArrayList<>();
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(video.getAbsolutePath());
            String d = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long durationMs = (d == null) ? 0 : Long.parseLong(d);
            if (durationMs <= 0) return frames;

            long margin = Math.min(400, durationMs / 10);
            long start = margin;
            long end = durationMs - margin;
            for (int i = 0; i < VIDEO_FRAMES; i++) {
                long tMs = start + (end - start) * i / (VIDEO_FRAMES - 1);
                Bitmap bmp = retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST);
                if (bmp == null) continue;
                frames.add(toJpeg(scaleDown(bmp, VIDEO_FRAME_SIDE)));
            }
        } catch (Exception e) {
            // on renvoie ce qu'on a pu extraire
        } finally {
            try { retriever.release(); } catch (Exception ignored) { }
        }
        return frames;
    }

    private Bitmap scaleDown(Bitmap bmp, int maxSide) {
        int big = Math.max(bmp.getWidth(), bmp.getHeight());
        if (big <= maxSide) return bmp;
        float s = (float) maxSide / big;
        return Bitmap.createScaledBitmap(bmp, Math.round(bmp.getWidth() * s), Math.round(bmp.getHeight() * s), true);
    }

    private void setButtonsEnabled(boolean enabled) {
        btnReconnaitre.setEnabled(enabled);
        btnEnregistrer.setEnabled(enabled);
        btnVideo.setEnabled(enabled);
    }

    // ---------------------------------------------------------------- Réseau

    private String baseUrl() {
        String url = etServer.getText().toString().trim();
        if (!url.startsWith("http")) url = "http://" + url;
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private void sendRecognize(byte[] jpeg) {
        tvResultat.setText("Analyse en cours…");
        RequestBody body = new MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file", "photo.jpg",
                        RequestBody.create(MediaType.parse("image/jpeg"), jpeg))
                .build();
        Request req = new Request.Builder().url(baseUrl() + "/recognize").post(body).build();

        client.newCall(req).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                runOnUiThread(() -> tvResultat.setText("Serveur injoignable : " + e.getMessage()));
            }
            @Override public void onResponse(Call call, Response response) throws IOException {
                final String txt = response.body().string();
                final boolean ok = response.isSuccessful();
                runOnUiThread(() -> {
                    try {
                        JSONObject j = new JSONObject(txt);
                        if (!ok) {
                            tvResultat.setText("Erreur : " + j.optString("detail", txt));
                        } else if (j.optBoolean("identified")) {
                            tvResultat.setText("✅ " + j.getString("name")
                                    + "\nDistance : " + j.optDouble("distance")
                                    + "\nMode : " + j.optString("mode_used"));
                        } else {
                            tvResultat.setText("❌ Personne non reconnue"
                                    + "\nDistance : " + j.optDouble("distance"));
                        }
                    } catch (Exception e) {
                        tvResultat.setText("Réponse invalide : " + txt);
                    }
                });
            }
        });
    }

    private void sendRegister(String name, List<byte[]> photos) {
        tvResultat.setText("Envoi des " + photos.size() + " photos…");
        MultipartBody.Builder mb = new MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("name", name);
        for (int i = 0; i < photos.size(); i++) {
            mb.addFormDataPart("files", "face_" + (i + 1) + ".jpg",
                    RequestBody.create(MediaType.parse("image/jpeg"), photos.get(i)));
        }
        Request req = new Request.Builder().url(baseUrl() + "/register").post(mb.build()).build();

        client.newCall(req).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                runOnUiThread(() -> tvResultat.setText("Serveur injoignable : " + e.getMessage()));
            }
            @Override public void onResponse(Call call, Response response) throws IOException {
                final String txt = response.body().string();
                final boolean ok = response.isSuccessful();
                runOnUiThread(() -> {
                    try {
                        JSONObject j = new JSONObject(txt);
                        if (ok) {
                            tvResultat.setText("✅ " + j.getString("message") + "\nID : " + j.getInt("user_id"));
                            currentMode = MODE_RECOGNIZE;
                        } else {
                            tvResultat.setText("Erreur : " + j.optString("detail", txt)
                                    + "\nRecommencez l'enregistrement.");
                        }
                    } catch (Exception e) {
                        tvResultat.setText("Réponse invalide : " + txt);
                    }
                    registerPhotos.clear();
                });
            }
        });
    }

    /** NOUVEAU : envoie les frames de la vidéo à /enroll (création ou enrichissement de la personne). */
    private void sendEnroll(String name, List<byte[]> frames) {
        tvResultat.setText("Envoi de " + frames.size() + " images au serveur…");
        MultipartBody.Builder mb = new MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("name", name);
        for (int i = 0; i < frames.size(); i++) {
            mb.addFormDataPart("files", "frame_" + (i + 1) + ".jpg",
                    RequestBody.create(MediaType.parse("image/jpeg"), frames.get(i)));
        }
        Request req = new Request.Builder().url(baseUrl() + "/enroll").post(mb.build()).build();

        client.newCall(req).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                runOnUiThread(() -> {
                    setButtonsEnabled(true);
                    tvResultat.setText("Serveur injoignable : " + e.getMessage());
                });
            }
            @Override public void onResponse(Call call, Response response) throws IOException {
                final String txt = response.body().string();
                final boolean ok = response.isSuccessful();
                runOnUiThread(() -> {
                    setButtonsEnabled(true);
                    try {
                        JSONObject j = new JSONObject(txt);
                        if (ok) {
                            tvResultat.setText("✅ " + j.getString("message")
                                    + "\nPersonne : " + j.getString("name")
                                    + "\nVisages détectés : " + j.getInt("faces_detected")
                                    + " / " + j.getInt("frames_received")
                                    + "\nAjoutés : " + j.getInt("faces_added")
                                    + "\nTotal en base : " + j.getInt("total_images"));
                        } else {
                            tvResultat.setText("Erreur : " + j.optString("detail", txt));
                        }
                    } catch (Exception e) {
                        tvResultat.setText("Réponse invalide : " + txt);
                    }
                });
            }
        });
    }
}
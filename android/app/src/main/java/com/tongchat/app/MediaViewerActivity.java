package com.tongchat.app;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.VideoView;

import androidx.appcompat.app.AppCompatActivity;

import java.io.File;

/** App 内图片查看（双指缩放 / 拖动 / 双击）和视频播放。 */
public class MediaViewerActivity extends AppCompatActivity {

    private VideoView video;
    private File file;
    private String kind = "image";
    private String mime = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_media);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);

        String path = getIntent().getStringExtra("path");
        kind = getIntent().getStringExtra("kind");
        if (kind == null || kind.isEmpty()) kind = "image";
        String name = getIntent().getStringExtra("name");
        mime = getIntent().getStringExtra("mime");
        if (mime == null) mime = "";
        if (path == null || path.isEmpty()) {
            finish();
            return;
        }
        file = new File(path);
        if (!file.exists()) {
            Ui.toast(this, "文件已失效");
            finish();
            return;
        }

        TextView title = findViewById(R.id.mediaTitle);
        title.setText(name == null || name.isEmpty() ? (kind.equals("video") ? "视频" : "图片") : name);
        findViewById(R.id.mediaBack).setOnClickListener(v -> finish());
        findViewById(R.id.mediaSave).setOnClickListener(v -> save());

        if ("video".equals(kind)) {
            showVideo();
        } else {
            showImage();
        }
    }

    private void showImage() {
        View image = findViewById(R.id.mediaImage);
        image.setVisibility(View.VISIBLE);
        Bitmap bmp = MediaUtils.decodeFile(file, 3200);
        if (bmp == null) {
            Ui.toast(this, "图片无法解码");
            finish();
            return;
        }
        ((ZoomImageView) image).setImageBitmap(bmp);
    }

    private void showVideo() {
        video = findViewById(R.id.mediaVideo);
        video.setVisibility(View.VISIBLE);
        MediaController controller = new MediaController(this);
        controller.setAnchorView(video);
        video.setMediaController(controller);
        video.setVideoURI(Uri.fromFile(file));
        video.setOnPreparedListener(mp -> {
            mp.setLooping(false);
            video.start();
        });
        video.setOnErrorListener((mp, what, extra) -> {
            Ui.toast(this, "视频播放失败");
            return true;
        });
    }

    private void save() {
        String name = getIntent().getStringExtra("name");
        if (name == null || name.trim().isEmpty()) {
            name = kind.equals("video") ? "VID_" + System.currentTimeMillis() + ".mp4"
                    : "IMG_" + System.currentTimeMillis() + ".jpg";
        }
        boolean ok = MediaUtils.saveToDownloads(this, file, name, mime);
        Ui.toast(this, ok ? "已保存到手机“下载”目录" : "保存失败");
    }

    @Override
    protected void onDestroy() {
        if (video != null) {
            try {
                video.stopPlayback();
            } catch (Exception ignored) {}
        }
        super.onDestroy();
    }
}

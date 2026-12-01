package cn.local.networktoolbox;

import android.content.Context;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 一次读取生成应用私有缓存。查看和搜索按偏移分页，
 * 保存与只读接口直接读取同一原始文件，保留系统返回的字节。
 */
final class RawWifiReport {
    private static final int PAGE_BYTES = 8192;
    private final File file;
    private final List<Long> offsets;

    private RawWifiReport(File file, List<Long> offsets) {
        this.file = file;
        this.offsets = offsets;
    }

    static RawWifiReport capture(Context context) throws IOException, InterruptedException {
        File file = File.createTempFile("wifi-report-", ".txt", context.getCacheDir());
        Process process = null;
        boolean complete = false;
        try {
            process = new ProcessBuilder("su", "-c", "/system/bin/dumpsys -t 25 wifi")
                .redirectErrorStream(true).redirectOutput(file).start();
            if (!process.waitFor(40, TimeUnit.SECONDS)) {
                throw new IOException("等待 root 授权或 Wi-Fi 系统服务超时");
            }
            if (process.exitValue() != 0 || file.length() == 0) {
                throw new IOException("系统原文读取失败，请在 root 管理器中检查授权");
            }
            List<Long> offsets = new ArrayList<>();
            try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
                long offset = 0;
                while (offset < input.length()) {
                    offsets.add(offset);
                    offset = endOfPage(input, offset);
                }
                offsets.add(offset);
            }
            complete = true;
            return new RawWifiReport(file, offsets);
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            if (!complete) file.delete();
        }
    }

    private static long endOfPage(RandomAccessFile input, long start) throws IOException {
        long end = start + PAGE_BYTES;
        if (end >= input.length()) return input.length();
        long searchStart = end - 1024;
        byte[] tail = new byte[1024];
        input.seek(searchStart);
        input.readFully(tail);
        for (int i = tail.length - 1; i >= 0; i--) {
            if (tail[i] == '\n') return searchStart + i + 1;
        }
        // A long log line may span pages. Split only between UTF-8 code points.
        input.seek(end);
        while ((input.read() & 0xc0) == 0x80) input.seek(--end);
        return end;
    }

    int pageCount() {
        return offsets.size() - 1;
    }

    String page(int index) throws IOException {
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            long start = offsets.get(index);
            byte[] bytes = new byte[(int) (offsets.get(index + 1) - start)];
            input.seek(start);
            input.readFully(bytes);
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    int findNext(String text, int currentPage) throws IOException {
        String needle = text.toLowerCase(Locale.ROOT);
        for (int offset = 1; offset <= pageCount(); offset++) {
            int index = (currentPage + offset) % pageCount();
            if (page(index).toLowerCase(Locale.ROOT).contains(needle)) return index;
        }
        return -1;
    }

    void copyTo(OutputStream output) throws IOException {
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] chunk = new byte[16384];
            int count;
            while ((count = input.read(chunk)) != -1) output.write(chunk, 0, count);
        }
    }

    ParcelFileDescriptor openReadOnly() throws IOException {
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    void delete() {
        file.delete();
    }
}

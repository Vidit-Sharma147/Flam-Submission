package com.example.queuectl;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class Tailer {
    private static final int DEFAULT_READ_BYTES = 64 * 1024; // 64KB

    public static List<String> readLastLines(Path path, int maxLines) throws IOException {
        long fileLength = path.toFile().length();
        int toRead = (int) Math.min(DEFAULT_READ_BYTES, fileLength);
        byte[] buf = new byte[toRead];
        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r")) {
            raf.seek(Math.max(0, fileLength - toRead));
            int read = raf.read(buf);
            if (read <= 0) return new ArrayList<>();
            // decode UTF-8
            CharsetDecoder dec = Charset.forName("UTF-8").newDecoder();
            dec.onMalformedInput(CodingErrorAction.REPLACE);
            dec.onUnmappableCharacter(CodingErrorAction.REPLACE);
            CharBuffer cb = dec.decode(ByteBuffer.wrap(buf, 0, read));
            String text = cb.toString();
            String[] lines = text.split("\r?\n");
            List<String> out = new ArrayList<>();
            for (int i = Math.max(0, lines.length - maxLines); i < lines.length; i++) out.add(lines[i]);
            return out;
        }
    }

    public static void follow(Path path, Consumer<String> lineConsumer) throws IOException, InterruptedException {
        CharsetDecoder dec = Charset.forName("UTF-8").newDecoder();
        dec.onMalformedInput(CodingErrorAction.REPLACE);
        dec.onUnmappableCharacter(CodingErrorAction.REPLACE);

        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r")) {
            long pos = raf.length();
            raf.seek(pos);
            byte[] buf = new byte[4096];
            while (true) {
                int read = raf.read(buf);
                if (read > 0) {
                    // decode bytes read
                    CharBuffer cb = dec.decode(ByteBuffer.wrap(buf, 0, read));
                    String s = cb.toString();
                    String[] lines = s.split("\r?\n");
                    for (String line : lines) {
                        if (!line.isEmpty()) lineConsumer.accept(line);
                    }
                    pos = raf.getFilePointer();
                } else {
                    // check for rotation/truncate
                    long len = path.toFile().length();
                    if (len < pos) {
                        // file truncated or rotated, seek to start
                        raf.seek(0);
                        pos = 0;
                    }
                    Thread.sleep(500);
                }
            }
        }
    }
}

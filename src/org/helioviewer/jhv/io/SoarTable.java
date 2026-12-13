package org.helioviewer.jhv.io;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

import org.helioviewer.jhv.app.Log;

import uk.ac.starlink.table.ColumnInfo;
import uk.ac.starlink.table.StarTable;
import uk.ac.starlink.table.TableFormatException;
import uk.ac.starlink.table.TableSink;
import uk.ac.starlink.util.Compression;
import uk.ac.starlink.votable.VOTableBuilder;

class SoarTable {

    static {
        Log.setLoggerLevel("uk.ac.starlink", Level.WARNING); // shut-up info logs
    }

    public static List<SoarClient.DataItem> get(URI uri) throws Exception {
        List<SoarClient.DataItem> items = new ArrayList<>();
        TableSink sink = new TableSink() {
            private int col_id = -1;
            private int col_format = -1;
            private int col_size = -1;

            @Override
            public void acceptMetadata(StarTable meta) throws TableFormatException {
                int num = meta.getColumnCount();
                for (int i = 0; i < num; i++) {
                    ColumnInfo col_info = meta.getColumnInfo(i);
                    String col_name = col_info.getName();
                    Class<?> col_class = col_info.getContentClass();
                    if (String.class == col_class && "Item Id".equals(col_name))
                        col_id = i;
                    if (String.class == col_class && "File Format".equals(col_name))
                        col_format = i;
                    if (Long.class == col_class && "File Size".equals(col_name))
                        col_size = i;
                }
                if (col_id == -1)
                    throw new TableFormatException("Column \"Item Id\" not found: " + uri);
                if (col_format == -1)
                    throw new TableFormatException("Column \"File Format\" not found: " + uri);
                if (col_size == -1)
                    throw new TableFormatException("Column \"File Size\" not found: " + uri);
            }

            @Override
            public void acceptRow(Object[] row) {
                String format = (String) row[col_format];
                try {
                    items.add(new SoarClient.DataItem(
                            (String) row[col_id],
                            SoarClient.SoarFileFormat.valueOf(format),
                            ((Number) row[col_size]).longValue()));
                } catch (IllegalArgumentException e) {
                    Log.warn("Ignoring unknown SOAR data format: " + format, e);
                }
            }

            @Override
            public void endRows() {
            }
        };

        try (NetClient nc = NetClient.of(uri);
             InputStream in = new BufferedInputStream(Compression.decompressStatic(nc.getStream()))) {
            new VOTableBuilder().streamStarTable(in, sink, null);
        }
        return items;
    }

}

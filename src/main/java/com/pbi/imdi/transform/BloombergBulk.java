package com.pbi.imdi.transform;

import java.util.*;

/** Bloomberg two-dimensional bulk encoding: ;2;rows;columns;type;value;... */
public final class BloombergBulk {
    private BloombergBulk() { }
    public static List<List<String>> decode(String value) {
        String[] tokens = value.split(";", -1);
        if (tokens.length < 4 || !tokens[0].isEmpty() || !tokens[1].equals("2"))
            throw new IllegalArgumentException("Unsupported Bloomberg bulk encoding; expected ;2;rows;columns");
        int rows = Integer.parseInt(tokens[2]), columns = Integer.parseInt(tokens[3]);
        if (rows < 0 || columns < 1 || columns > 1000 || rows > 100000)
            throw new IllegalArgumentException("Invalid Bloomberg bulk dimensions");
        long expected = 4L + 2L * rows * columns;
        if (!(tokens.length == expected || (tokens.length == expected + 1 && tokens[tokens.length - 1].isEmpty())))
            throw new IllegalArgumentException("Truncated or inconsistent Bloomberg bulk field");
        List<List<String>> result = new ArrayList<>();
        int position = 4;
        for (int row = 0; row < rows; row++) {
            List<String> record = new ArrayList<>();
            for (int column = 0; column < columns; column++) {
                if (!tokens[position].matches("[0-9]+")) throw new IllegalArgumentException("Invalid Bloomberg bulk type tag");
                position++;
                record.add(tokens[position++]);
            }
            result.add(Collections.unmodifiableList(record));
        }
        return Collections.unmodifiableList(result);
    }
}

import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteDoneException;
import android.database.sqlite.SQLiteException;

/** Run against the production native_sqlite.cpp bridge and framework jar. */
public final class SQLiteConnectionConfigurationCheck {
    private static void expect(Class<? extends Throwable> type, Runnable operation) {
        try { operation.run(); }
        catch (Throwable error) {
            if (type.isInstance(error)) return;
            throw new AssertionError("Expected " + type.getName(), error);
        }
        throw new AssertionError("Expected " + type.getName());
    }

    public static void main(String[] args) {
        System.load(args[0]);
        SQLiteDatabase db = SQLiteDatabase.create(null);
        try {
            db.execPerConnectionSQL("PRAGMA trusted_schema=OFF", null);
            if (db.compileStatement("PRAGMA trusted_schema").simpleQueryForLong() != 0)
                throw new AssertionError("PRAGMA was not applied");
            db.execPerConnectionSQL("PRAGMA trusted_schema=ON", new Object[0]);
            if (db.compileStatement("PRAGMA trusted_schema").simpleQueryForLong() != 1)
                throw new AssertionError("Empty argument array was not applied");
            db.execPerConnectionSQL("PRAGMA cache_size", null);
            db.execPerConnectionSQL("SELECT ?", new Object[]{"configuration"});
            expect(SQLiteDoneException.class,
                () -> db.execPerConnectionSQL("SELECT 1 WHERE 0", null));
            expect(IllegalArgumentException.class,
                () -> db.execPerConnectionSQL(null, null));
            expect(IllegalArgumentException.class,
                () -> db.execPerConnectionSQL("CREATE TABLE forbidden (value)", null));
            expect(IllegalArgumentException.class,
                () -> db.execPerConnectionSQL("SELECT 1", new Object[]{1}));
            expect(SQLiteException.class,
                () -> db.execPerConnectionSQL("SELECT * FROM missing_table", null));
            // Preserve the separate, stricter execSQL contract.
            expect(IllegalArgumentException.class, () -> db.execSQL("PRAGMA user_version=1", null));
            expect(SQLiteException.class, () -> db.execSQL("SELECT 1"));
            db.execSQL("CREATE TABLE normal (value)");
            db.execSQL("INSERT INTO normal VALUES (?)", new Object[]{42});
            if (db.compileStatement("SELECT value FROM normal").simpleQueryForLong() != 42)
                throw new AssertionError("Ordinary bound SQL regressed");
        } finally { db.close(); }
        expect(IllegalStateException.class, () -> db.execPerConnectionSQL("SELECT 1", null));
        System.out.println("PASS: connection configuration, null/empty/bound arguments, errors and execSQL contracts");
    }
}

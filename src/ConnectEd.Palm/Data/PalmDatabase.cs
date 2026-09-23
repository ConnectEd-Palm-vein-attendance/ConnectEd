using System.IO;
using Microsoft.Data.Sqlite;

namespace ConnectEd.Palm.Data;

/// <summary>
/// Local system-of-record for enrolled palm templates. SQLite file under %LOCALAPPDATA%.
/// Templates are stored DPAPI-encrypted; everything else is plain metadata.
/// </summary>
public sealed class PalmDatabase
{
    private readonly string _connectionString;

    public string FilePath { get; }

    public PalmDatabase(string? path = null)
    {
        FilePath = path ?? Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "ConnectEd.Palm", "palm.db");
        Directory.CreateDirectory(Path.GetDirectoryName(FilePath)!);
        _connectionString = new SqliteConnectionStringBuilder { DataSource = FilePath }.ToString();
        Initialise();
    }

    private void Initialise()
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText =
            """
            CREATE TABLE IF NOT EXISTS users (
                user_id      INTEGER PRIMARY KEY,
                name         TEXT NOT NULL,
                template_enc BLOB NOT NULL,
                algo_version TEXT NOT NULL DEFAULT '',
                created_utc  TEXT NOT NULL
            );
            """;
        cmd.ExecuteNonQuery();
    }

    private SqliteConnection Open()
    {
        var c = new SqliteConnection(_connectionString);
        c.Open();
        return c;
    }

    public IReadOnlyList<EnrolledUser> GetAll()
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = "SELECT user_id, name, template_enc, algo_version, created_utc FROM users ORDER BY name;";
        using var r = cmd.ExecuteReader();

        var list = new List<EnrolledUser>();
        while (r.Read())
        {
            byte[] enc = (byte[])r["template_enc"];
            byte[] template;
            try { template = TemplateProtector.Unprotect(enc); }
            catch { template = Array.Empty<byte>(); } // wrong user / corrupt -> skip usage, keep row visible

            list.Add(new EnrolledUser
            {
                UserId = r.GetInt32(0),
                Name = r.GetString(1),
                Template = template,
                AlgoVersion = r.GetString(3),
                CreatedUtc = DateTime.Parse(r.GetString(4), null, System.Globalization.DateTimeStyles.RoundtripKind),
            });
        }
        return list;
    }

    public int NextUserId()
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = "SELECT COALESCE(MAX(user_id), 0) + 1 FROM users;";
        return Convert.ToInt32(cmd.ExecuteScalar());
    }

    public bool NameExists(string name)
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = "SELECT 1 FROM users WHERE name = $n COLLATE NOCASE LIMIT 1;";
        cmd.Parameters.AddWithValue("$n", name);
        return cmd.ExecuteScalar() is not null;
    }

    public void Add(EnrolledUser user)
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText =
            """
            INSERT INTO users (user_id, name, template_enc, algo_version, created_utc)
            VALUES ($id, $name, $tpl, $algo, $created);
            """;
        cmd.Parameters.AddWithValue("$id", user.UserId);
        cmd.Parameters.AddWithValue("$name", user.Name);
        cmd.Parameters.AddWithValue("$tpl", TemplateProtector.Protect(user.Template));
        cmd.Parameters.AddWithValue("$algo", user.AlgoVersion);
        cmd.Parameters.AddWithValue("$created", user.CreatedUtc.ToString("O"));
        cmd.ExecuteNonQuery();
    }

    public void Remove(int userId)
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = "DELETE FROM users WHERE user_id = $id;";
        cmd.Parameters.AddWithValue("$id", userId);
        cmd.ExecuteNonQuery();
    }

    public void Clear()
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = "DELETE FROM users;";
        cmd.ExecuteNonQuery();
    }
}

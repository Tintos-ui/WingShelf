"""Host tests only. Execute the production SQL on a real SQLite file, without an Android runtime."""
import base64
import json
import sqlite3
import sys

db = sqlite3.connect(sys.argv[1], isolation_level=None)
for line in sys.stdin:
    try:
        sql, args = json.loads(line)
        bound = [base64.b64decode(arg["blob"]) if isinstance(arg, dict) else arg for arg in args]
        for row in db.execute(sql, bound):
            print(json.dumps([base64.b64encode(v).decode() if isinstance(v, bytes) else v for v in row]))
        print("ok", flush=True)
    except sqlite3.Error as error:
        print("error " + str(error), flush=True)
db.close()

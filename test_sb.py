import urllib.request
import urllib.error
import json
import ssl

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

url = "https://nmhgdhehsfcootlqwumw.supabase.co/rest/v1"
key = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Im5taGdkaGVoc2Zjb290bHF3dW13Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODgzMjc1OTEsImV4cCI6MjEwMzkwMzU5MX0.ThJvtEr2kmmaPQIPFBy-bCJIliHVqv2m_2SS-ZR2Gm0"

def test_supabase(label, base_url, key):
    print(f"\n--- Testing {label} ({base_url}) ---")
    req = urllib.request.Request(f"{base_url}/sales_calls?limit=1", headers={
        "apikey": key,
        "Authorization": f"Bearer {key}"
    })
    try:
        with urllib.request.urlopen(req, context=ctx, timeout=10) as resp:
            data = json.loads(resp.read().decode())
            print(f"[OK] {label} query succeeded: {data}")
    except urllib.error.HTTPError as e:
        print(f"[FAIL] {label} HTTP error {e.code}: {e.read().decode()}")
    except Exception as e:
        print(f"[FAIL] {label} Exception: {e}")

test_supabase("SUPABASE_NEW", url, key)

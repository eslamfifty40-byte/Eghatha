import sys,json,uuid; sys.path.insert(0,'/home/hatch/workspace/custom-connectors/custom.supabase/bin')
from supabase_api import execute, PROJECT_REF
slug='eghatha-api'
local='/home/hatch/workspace/eghatha/supabase/functions/eghatha-api/index.ts'
boundary='----b'+uuid.uuid4().hex; out=bytearray()
def part(h,b):
    out.extend(f'--{boundary}\r\n'.encode())
    for x in h: out.extend(f'{x}\r\n'.encode())
    out.extend(b'\r\n'); out.extend(b); out.extend(b'\r\n')
part(['Content-Disposition: form-data; name="metadata"','Content-Type: application/json'],json.dumps({'name':slug,'verify_jwt':False,'entrypoint_path':'index.ts'}).encode())
part(['Content-Disposition: form-data; name="file"; filename="index.ts"','Content-Type: application/octet-stream'],open(local,'rb').read())
out.extend(f'--{boundary}--\r\n'.encode())
s,r=execute('POST',f'/v1/projects/{PROJECT_REF}/functions/deploy?slug={slug}',data=bytes(out),content_type=f'multipart/form-data; boundary={boundary}',timeout=300)
print(slug,s,r.get('version') if isinstance(r,dict) else str(r)[:300])

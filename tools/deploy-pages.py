#!/usr/bin/env python3
"""Deploy Eghatha PWA to Cloudflare Pages (eghatha-app).

Assets are uploaded one file per cloudflare-execute call: passing all
files base64 in a single argv died with E2BIG once the new icons grew,
and fetching raw GitHub URLs from inside execute is 403-blocked.
Web icon PNGs are palette-quantized in-repo so each call stays <128KB.
"""
import base64, hashlib, json, subprocess, sys, pathlib
ROOT = pathlib.Path("/home/hatch/workspace/eghatha")
FILES = {"/index.html":"index.html","/manifest.webmanifest":"manifest.webmanifest","/sw.js":"sw.js",
 "/icon-192.png":"icon-192.png","/icon-512.png":"icon-512.png",
 "/icon-maskable-512.png":"icon-maskable-512.png","/apple-touch-icon.png":"apple-touch-icon.png",
 "/favicon-32.png":"favicon-32.png","/favicon.ico":"favicon.ico"}
CT = {".html":"text/html",".webmanifest":"application/manifest+json",
 ".js":"application/javascript",".png":"image/png",".ico":"image/x-icon"}
assets = {}
for path, name in FILES.items():
    data = (ROOT/name).read_bytes()
    if path.endswith(".html"):
        assert data.lstrip().lower().startswith(b"<!doctype html") and "إغاثة".encode() in data
    b = base64.b64encode(data).decode(); ext = path.rsplit(".",1)[-1]
    assets[path] = (hashlib.sha256((b+ext).encode()).hexdigest()[:32], b, CT["."+ext])
manifest = {p:h for p,(h,b,c) in assets.items()}
def run(code):
    p = subprocess.run(["/opt/hatch/bin/cloudflare","execute","--arguments-json",json.dumps({"code":code})],
                       capture_output=True, text=True, timeout=300)
    print(p.stdout[-800:]); print(p.stderr[-400:], file=sys.stderr)
    if p.returncode != 0 or '"isError":true' in p.stdout.replace(" ",""):
        raise SystemExit("cloudflare execute failed")
    return p.stdout
run('''async () => {
  const list = await cloudflare.request({method:"GET",path:`/accounts/${accountId}/pages/projects`});
  if (list.result.some(p=>p.name==="eghatha-app")) return {exists:true};
  const c = await cloudflare.request({method:"POST",path:`/accounts/${accountId}/pages/projects`,
    body:{name:"eghatha-app",production_branch:"main"}});
  return {created:c.result.name,subdomain:c.result.subdomain};
}''')
for path,(h,b,ct) in assets.items():
    print("upload", path, len(b))
    run(f'''async () => {{
      const tok = await cloudflare.request({{method:"GET",
        path:`/accounts/${{accountId}}/pages/projects/eghatha-app/upload-token`}});
      const H = {{Authorization:`Bearer ${{tok.result.jwt}}`, "Content-Type":"application/json"}};
      const api = "https://api.cloudflare.com/client/v4/pages/assets";
      let r = await fetch(api+"/check-missing", {{method:"POST", headers:H, body:JSON.stringify({{hashes:["{h}"]}})}});
      let j = await r.json();
      if (!j.success) throw new Error("check "+JSON.stringify(j.errors));
      if ((j.result||[]).length) {{
        r = await fetch(api+"/upload", {{method:"POST", headers:H,
          body:JSON.stringify([{{key:"{h}",value:{json.dumps(b)},metadata:{{contentType:"{ct}"}},base64:true}}])}});
        j = await r.json();
        if (!j.success) throw new Error("upload "+JSON.stringify(j.errors));
      }}
      r = await fetch(api+"/upsert-hashes", {{method:"POST", headers:H, body:JSON.stringify({{hashes:["{h}"]}})}});
      j = await r.json();
      if (!j.success) throw new Error("upsert "+JSON.stringify(j.errors));
      return {{path:{json.dumps(path)},ok:true}};
    }}''')
run(f'''async () => {{
  const manifest = {json.dumps(manifest)};
  const form = new FormData();
  form.append("manifest", JSON.stringify(manifest));
  form.append("branch", "main");
  const dep = await cloudflare.request({{method:"POST",
    path:`/accounts/${{accountId}}/pages/projects/eghatha-app/deployments`, body:form}});
  return {{id:dep.result.id,url:dep.result.url,env:dep.result.environment}};
}}''')
print("DEPLOYED", manifest)

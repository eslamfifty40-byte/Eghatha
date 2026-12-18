#!/usr/bin/env python3
import base64,hashlib,json,subprocess,sys,pathlib
ROOT=pathlib.Path("/home/hatch/workspace/eghatha")
FILES={"/index.html":"index.html","/manifest.webmanifest":"manifest.webmanifest","/sw.js":"sw.js",
 "/icon-192.png":"icon-192.png","/icon-512.png":"icon-512.png",
 "/icon-maskable-512.png":"icon-maskable-512.png","/apple-touch-icon.png":"apple-touch-icon.png",
 "/favicon-32.png":"favicon-32.png","/favicon.ico":"favicon.ico"}
CT={".html":"text/html",".webmanifest":"application/manifest+json",".js":"application/javascript",".png":"image/png",".ico":"image/x-icon"}
assets={}
for path,name in FILES.items():
    data=(ROOT/name).read_bytes()
    if path.endswith(".html"):
        assert data.lstrip().lower().startswith(b"<!doctype html") and "إغاثة".encode() in data
    b=base64.b64encode(data).decode(); ext=path.rsplit(".",1)[-1]
    assets[path]=(hashlib.sha256((b+ext).encode()).hexdigest()[:32],b)
manifest={p:h for p,(h,b) in assets.items()}
files={p:b for p,(h,b) in assets.items()}
cts={p:CT["."+p.rsplit(".",1)[-1]] for p in FILES}
def run(code):
    p=subprocess.run(["/opt/hatch/bin/cloudflare","execute","--arguments-json",json.dumps({"code":code})],
                     capture_output=True,text=True,timeout=240)
    print(p.stdout[-1200:]); print(p.stderr[-400:],file=sys.stderr)
    if p.returncode!=0: raise SystemExit(1)
# create project if missing
run('''async () => {
  const list = await cloudflare.request({method:"GET",path:`/accounts/${accountId}/pages/projects`});
  if (list.result.some(p=>p.name==="eghatha-app")) return {exists:true};
  const c = await cloudflare.request({method:"POST",path:`/accounts/${accountId}/pages/projects`,
    body:{name:"eghatha-app",production_branch:"main"}});
  return {created:c.result.name,subdomain:c.result.subdomain};
}''')
run(f'''async () => {{
  const files = {json.dumps(files)};
  const manifest = {json.dumps(manifest)};
  const cts = {json.dumps(cts)};
  const hashes = Object.values(manifest);
  const tok = await cloudflare.request({{method:"GET",
    path:`/accounts/${{accountId}}/pages/projects/eghatha-app/upload-token`}});
  const H = {{Authorization:`Bearer ${{tok.result.jwt}}`, "Content-Type":"application/json"}};
  const api = "https://api.cloudflare.com/client/v4/pages/assets";
  let r = await fetch(api+"/check-missing", {{method:"POST", headers:H, body:JSON.stringify({{hashes}})}});
  let j = await r.json();
  if (!j.success) throw new Error("check "+JSON.stringify(j.errors));
  const missing = j.result || [];
  if (missing.length) {{
    const upload = Object.entries(manifest).filter(([p,h])=>missing.includes(h))
      .map(([p,h])=>({{key:h,value:files[p],metadata:{{contentType:cts[p]}},base64:true}}));
    r = await fetch(api+"/upload", {{method:"POST", headers:H, body:JSON.stringify(upload)}});
    j = await r.json();
    if (!j.success) throw new Error("upload "+JSON.stringify(j.errors));
  }}
  r = await fetch(api+"/upsert-hashes", {{method:"POST", headers:H, body:JSON.stringify({{hashes}})}});
  j = await r.json();
  if (!j.success) throw new Error("upsert "+JSON.stringify(j.errors));
  const form = new FormData();
  form.append("manifest", JSON.stringify(manifest));
  form.append("branch", "main");
  const dep = await cloudflare.request({{method:"POST",
    path:`/accounts/${{accountId}}/pages/projects/eghatha-app/deployments`, body:form}});
  return {{id:dep.result.id,url:dep.result.url,env:dep.result.environment}};
}}''')
print("DEPLOYED",manifest)

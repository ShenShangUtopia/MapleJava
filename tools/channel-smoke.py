"""Read-only public-channel smoke test; no account, API key or Minecraft game binaries."""
import urllib.request,json,time,concurrent.futures,pathlib,sys

def fetch(url):
 req=urllib.request.Request(url,headers={'User-Agent':'MapleJava/0.5 (public channel compatibility test)','Accept':'application/json'})
 with urllib.request.urlopen(req,timeout=25) as r:return json.load(r)
rows=[]
def probe(name,url,check):
 t=time.monotonic()
 try:
  data=fetch(url);detail=check(data);return {'channel':name,'ok':True,'seconds':round(time.monotonic()-t,2),'detail':detail}
 except Exception as e:return {'channel':name,'ok':False,'seconds':round(time.monotonic()-t,2),'error':type(e).__name__,'detail':str(e)[:150]}
manifest=fetch('https://piston-meta.mojang.com/mc/game/version_manifest_v2.json')
rows.append({'channel':'Mojang version manifest','ok':True,'detail':{'release':manifest['latest']['release'],'snapshot':manifest['latest']['snapshot'],'count':len(manifest['versions'])}})
versions={x['id']:x for x in manifest['versions']}
tasks=[('Mojang '+v,versions[v]['url'],lambda d:{'id':d['id'],'javaVersion':d.get('javaVersion',{}).get('majorVersion',8),'type':d['type']}) for v in ['1.12.2','1.20.1','1.21.1']]
tasks.extend([
 ('BMCLAPI manifest','https://bmclapi2.bangbang93.com/mc/game/version_manifest_v2.json',lambda d:{'count':len(d['versions'])}),
 ('Fabric loaders','https://meta.fabricmc.net/v2/versions/loader/1.20.1',lambda d:{'count':len(d),'example':d[0]['loader']['version']}),
 ('Quilt loaders','https://meta.quiltmc.org/v3/versions/loader/1.20.1',lambda d:{'count':len(d),'example':d[0]['loader']['version']}),
 ('Modrinth modpack search','https://api.modrinth.com/v2/search?limit=3&facets=%5B%5B%22project_type%3Amodpack%22%5D%5D',lambda d:{'total':d['total_hits'],'returned':len(d['hits'])}),
 ('CurseForge without API key','https://api.curseforge.com/v1/mods/search?gameId=432&classId=4471&pageSize=1',lambda d:{'returned':len(d.get('data',[]))})])
with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:rows.extend(pool.map(lambda x:probe(*x),tasks))
result={'scope':'public metadata only; not full installs or device game compatibility','results':rows}
path=pathlib.Path(sys.argv[1] if len(sys.argv)>1 else 'channel-result.json');path.write_text(json.dumps(result,ensure_ascii=False,indent=2));print(json.dumps(result,ensure_ascii=False,indent=2))

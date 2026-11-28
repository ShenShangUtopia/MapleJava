"""Download one author-published mrpack and validate its advertised hash and root index; no game launch."""
import urllib.request,json,hashlib,zipfile,io,pathlib,sys
url='https://api.modrinth.com/v2/project/fabulously-optimized/version?game_versions=%5B%221.20.1%22%5D&loaders=%5B%22fabric%22%5D'
def get(u):
 with urllib.request.urlopen(urllib.request.Request(u,headers={'User-Agent':'MapleJava/0.5 (compatibility test)'}),timeout=40) as r:return r.read()
versions=json.loads(get(url));v=versions[0];f=next(x for x in v['files'] if x['filename'].endswith('.mrpack'));raw=get(f['url'])
assert hashlib.sha512(raw).hexdigest()==f['hashes']['sha512']
with zipfile.ZipFile(io.BytesIO(raw)) as z:
 assert z.testzip() is None
 index=json.loads(z.read('modrinth.index.json'))
result={'ok':True,'project':'fabulously-optimized','gameVersions':v['game_versions'],'packVersion':v['version_number'],'bytes':len(raw),'sha512Verified':True,'zipCRCVerified':True,'dependencies':index['dependencies'],'indexedFiles':len(index['files']),'scope':'published pack archive only; not dependency install or Android launch'}
pathlib.Path(sys.argv[1]).write_text(json.dumps(result,ensure_ascii=False,indent=2));print(json.dumps(result,ensure_ascii=False,indent=2))

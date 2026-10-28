"""Run after local MySQL app startup. Creates two synthetic STUDENT accounts.
Credentials, public-sample photos and report remain in ignored .cache/storage.
Requires the E photo venv and blank DeepSeek key. Does not purge accounts.
"""
from pathlib import Path
import requests,secrets,time,json,io,sys
from PIL import Image
R=Path(__file__).resolve().parents[3]; RT=R/'.cache/mysql-runtime'; RT.mkdir(parents=True,exist_ok=True); BASE='http://127.0.0.1:5173/api'; results=[]
def check(name,condition,detail=None):
 if not condition: raise AssertionError((name,detail))
 results.append({'check':name,'passed':True})
 (RT/'verification-report.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')
 print('PASS '+name,flush=True)
def req(s,method,path,status=200,csrf=True,**kw):
 if method!='GET' and csrf:
  c=s.get(BASE+'/account/csrf',timeout=15);c.raise_for_status(); d=c.json()['data'];kw.setdefault('headers',{})[d['headerName']]=d['token']
 r=s.request(method,BASE+path,timeout=180,**kw)
 if r.status_code!=status: raise AssertionError((method,path,status,r.status_code,r.text[:700]))
 return r
anon=requests.Session(); check('anonymous E rejected',req(anon,'GET','/ai-tools/photos/session',401).json()['code']=='UNAUTHENTICATED')
stamp=time.strftime('%m%d%H%M%S'); accounts=[];sessions=[]
for suffix in ('a','b'):
 creds={'username':'e_mysql_'+stamp+'_'+suffix,'password':secrets.token_hex(16)};accounts.append(creds)
 (RT/'test-accounts.json').write_text(json.dumps(accounts,indent=2),encoding='utf-8')
 s=requests.Session();d=req(s,'POST','/account/register',201,json=creds).json()['data'];check('register '+suffix,d['authenticated'] and d['user']['role']=='STUDENT',d)
 check('registered user identity '+suffix,req(s,'GET','/account/me').json()['data']['kind']=='USER');sessions.append(s)
a,b=sessions
req(a,'POST','/account/logout',json={});check('logout',req(a,'GET','/account/me').json()['data']['kind']=='ANONYMOUS')
wrong=req(a,'POST','/account/login',401,json={**accounts[0],'password':'wrong_password_for_test'});check('wrong password rejected',wrong.json()['code']=='INVALID_CREDENTIALS')
check('login with MySQL account',req(a,'POST','/account/login',json=accounts[0]).json()['data']['authenticated'])
check('duplicate username rejected',req(anon,'POST','/account/register',409,json=accounts[0]).json()['code']=='USERNAME_TAKEN')
check('CSRF required',req(a,'POST','/account/logout',403,csrf=False,json={}).status_code==403)
info=req(a,'GET','/ai-tools/copilot/session').json()['data'];check('DeepSeek remains unconfigured',not info['configured'] and info['mode']=='ACCOUNT_USER',info)
ctx={'localConfirmed':True,'externalProcessingConsent':True,'localResume':{'resumeId':'mysql-local-resume','versionId':'v1','revision':'r1','language':'zh-CN','targetId':'','targetRevision':'','profileRevision':'p1','sections':[{'sectionId':'s1','title':'虚构联调项目','content':'负责前端页面开发和接口联调。','factIds':['f1','f2']}]},'localFacts':{'profileId':'mysql-local-profile','revision':'p1','facts':[{'factId':'f1','module':'project','originalText':'负责前端页面开发。','confirmed':True},{'factId':'f2','module':'project','originalText':'负责接口联调。','confirmed':True}]}}
conv=req(a,'POST','/ai-tools/copilot/conversations',json=ctx).json()['data'];cid=conv['id'];cp='/ai-tools/copilot/conversations/'+cid
check('E creates account-owned local context',conv['state']=='OPEN' and conv['source']=='LOCAL_USER_SUPPLIED')
check('cross-account conversation hidden',req(b,'GET',cp,404).status_code==404)
err=req(a,'POST',cp+'/messages',503,json={'requestId':'mysql-chat-1','content':'请优化此段表达，保留事实。'}).json();check('chat missing-key error',err['code']=='AI_NOT_CONFIGURED',err)
after=req(a,'GET',cp).json()['data'];check('failed AI keeps original and no fake reply',after['base']==conv['base'] and not after['messages'] and after['result'] is None and after['state']=='OPEN',after)
err=req(a,'POST',cp+'/scores',503,json={'requestId':'mysql-score-1','externalProcessingConsent':True}).json();check('score missing-key error',err['code']=='AI_NOT_CONFIGURED',err)
check('no fabricated score',req(a,'GET',cp+'/scores').json()['data']==[])
err=req(a,'POST',cp+'/end',400,json={}).json();check('cannot generate candidate without successful conversation',err['code']!='OK',err)
info=req(a,'GET','/ai-tools/photos/session').json()['data'];check('local photo and outfit engines ready',info['engineAvailable'] and info['outfitAvailable'],info)
pp='/ai-tools/photos'; asset=req(a,'POST',pp,data=(R/'.tools/HivisionIDPhotos/demo/images/test0.jpg').read_bytes(),headers={'Content-Type':'image/jpeg'}).json()['data'];pid=asset['id'];path=pp+'/'+pid
(RT/'verification-state.json').write_text(json.dumps({'photoId':pid,'conversationId':cid},indent=2),encoding='utf-8')
check('photo upload',asset['originalAvailable'])
options={'size':'one-inch','background':'438EDB','beauty':0,'outfit':'none'}
asset=req(a,'POST',path+'/generate',json=options).json()['data']; img=req(a,'GET',path+'/images/preview'); im=Image.open(io.BytesIO(img.content));check('one-inch blue PNG and 300 DPI',im.size==(295,413) and im.format=='PNG' and all(abs(v-300)<1 for v in im.info['dpi']))
# Match the exact face protection mask used by the local suit adapter.
sys.path.insert(0,str(R/'docs/modules/ai-tools/photo-runtime'))
import outfit,cv2,numpy as np
baseline=np.array(im.convert('RGB')); labels=outfit.parse(baseline); mask=cv2.erode(np.isin(labels,np.arange(1,14)).astype(np.uint8),np.ones((5,5),np.uint8)).astype(bool)
check('face region detected',int(mask.sum())>500)
saved=None
for style in ('dark-suit','gray-suit'):
 asset=req(a,'POST',path+'/generate',json={**options,'outfit':style}).json()['data']
 data=req(a,'GET',path+'/images/preview').content; out=Image.open(io.BytesIO(data));diff=int(np.abs(np.array(out.convert('RGB')).astype(int)[mask]-baseline.astype(int)[mask]).max());check(style+' preserves original face pixels',diff==0)
 if saved is None:
  req(a,'POST',path+'/save',json={}); saved=req(a,'GET',path+'/images/saved?download=true').content;(RT/'verified-id-photo.png').write_bytes(saved)
 else:check('regeneration preserves saved dark suit',req(a,'GET',path+'/images/saved').content==saved and asset['saved']['outfit']=='dark-suit')
options.update(size='two-inch',background='FFFFFF',outfit='none')
req(a,'POST',path+'/generate',json=options);check('two-inch white preview',Image.open(io.BytesIO(req(a,'GET',path+'/images/preview').content)).size==(413,579))
check('cross-account photos list isolated',req(b,'GET',pp).json()['data']==[])
for method,suffix,kw in [('GET','/images/saved',{}),('DELETE','',{}),('POST','/generate',{'json':options})]:
 check('cross-account photo '+method+' rejected',req(b,method,path+suffix,404,**kw).status_code==404)
check('anonymous photo rejected',req(anon,'GET',path+'/images/saved',401).status_code==401)
req(a,'DELETE',path+'/original');check('delete original keeps saved image',req(a,'GET',path+'/images/saved').content==saved)
check('original unavailable after deletion',req(a,'GET',path+'/images/original',404).status_code==404)
new=requests.Session();req(new,'POST','/account/login',json=accounts[0]);check('new login session retains own saved photo',req(new,'GET',path+'/images/saved').content==saved)
req(a,'DELETE',cp);print('All live MySQL checks passed. Synthetic test credentials are in ignored test-accounts.json.',flush=True)

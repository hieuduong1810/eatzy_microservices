"""Bounded, read-only resource/DB/lag samples from eatzy-load only. No env or token output."""
import argparse, datetime, json, pathlib, subprocess, time
ROOT=pathlib.Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser();parser.add_argument('--seconds',type=int,default=2700);parser.add_argument('--interval',type=int,default=10)
parser.add_argument('--output-prefix',choices=['demo-load','demo-stress'],default='demo-load');args=parser.parse_args()
assert 30<=args.seconds<=3600 and 5<=args.interval<=60
folder=ROOT/'performance/results';folder.mkdir(parents=True,exist_ok=True)
compose=['docker','compose','-p','eatzy-load','-f',str(ROOT/'build/review/eatzy-load/compose.json')]
def run(command,data=None):
    r=subprocess.run(command,cwd=ROOT,input=data,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=45)
    if r.returncode:raise RuntimeError('Scoped metrics command failed')
    return r.stdout.decode()
ids=run(['docker','ps','-q','--filter','label=com.docker.compose.project=eatzy-load']).split()
assert ids
services=[]
for cid in ids:
    details=json.loads(run(['docker','inspect',cid]))[0]
    assert details['Config']['Labels']['com.docker.compose.project']=='eatzy-load'
    services.append({'id':cid,'name':details['Name'].lstrip('/'),'imageId':details['Image'],
        'memoryLimitBytes':details['HostConfig']['Memory'],'nanoCpus':details['HostConfig']['NanoCpus']})
machine=json.loads(run(['docker','info','--format','{{json .}}']))
metadata={'dockerMemoryBytes':machine['MemTotal'],'dockerCpus':machine['NCPU'],'dockerVersion':machine['ServerVersion'],
    'capturedAt':datetime.datetime.now(datetime.timezone.utc).isoformat(),'services':services,
    'scope':'Isolated eatzy-load; routing/weather stubbed; no frontend build during the measurement window'}
(folder/(args.output_prefix+'-resources.json')).write_text(json.dumps(metadata,indent=2))
target=folder/(args.output_prefix+'-samples.ndjson');end=time.monotonic()+args.seconds;index=0
with target.open('w',encoding='utf-8') as output:
    while time.monotonic()<end:
        sample={'capturedAt':datetime.datetime.now(datetime.timezone.utc).isoformat()}
        try:
            stats=run(['docker','stats','--no-stream','--format','{{json .}}',*ids])
            sample['containers']=[json.loads(row) for row in stats.splitlines() if row.strip()]
            query="SELECT VARIABLE_NAME,VARIABLE_VALUE FROM information_schema.GLOBAL_STATUS WHERE VARIABLE_NAME IN ('THREADS_CONNECTED','THREADS_RUNNING','QUERIES','SLOW_QUERIES','INNODB_ROW_LOCK_WAITS','INNODB_ROW_LOCK_TIME','INNODB_BUFFER_POOL_READ_REQUESTS','INNODB_BUFFER_POOL_READS');"
            raw=run(compose+['exec','-T','demo-db','sh','-c','MYSQL_PWD="$MARIADB_ROOT_PASSWORD" mariadb -uroot -N'],query.encode())
            sample['database']=dict(row.split('\t',1) for row in raw.splitlines() if '\t' in row)
            if index%6==0:
                lag=run(compose+['exec','-T','kafka','kafka-consumer-groups','--bootstrap-server','localhost:29092','--all-groups','--describe'])
                sample['consumerLag']=[]
                for row in lag.splitlines():
                    fields=row.split()
                    if len(fields)>=6 and fields[2].isdigit() and fields[5].isdigit():
                        sample['consumerLag'].append({'group':fields[0],'topic':fields[1],'partition':int(fields[2]),'lag':int(fields[5])})
        except Exception as error:sample['failure']=type(error).__name__
        output.write(json.dumps(sample)+'\n');output.flush();index+=1
        time.sleep(args.interval)
print('Collected scoped resource/DB/consumer lag samples; no credentials logged.')

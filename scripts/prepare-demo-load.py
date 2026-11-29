"""Prepare an isolated full-stack load project; never imports owner env/data or resets a dataset."""
import argparse, json, os, pathlib, re, secrets, subprocess

ROOT=pathlib.Path(__file__).resolve().parents[1]
FOLDER=ROOT/'build/review/eatzy-load'
ENV=ROOT/'.env.load'
COMPOSE=FOLDER/'compose.json'

def run(args, data=None):
    result=subprocess.run(args,cwd=ROOT,input=data,stdout=subprocess.PIPE,stderr=subprocess.PIPE)
    if result.returncode:raise RuntimeError('Load fixture command failed: '+str(args[0])+'; diagnostics suppressed to protect credentials')
    return result.stdout

def prepare():
    FOLDER.mkdir(parents=True,exist_ok=True)
    if not ENV.exists():
        text=(ROOT/'.env.example').read_text(encoding='utf-8')
        values={'JWT_KEYSTORE_FILE':'./local/load-secrets/eatzy.jks','DB_PASSWORD':secrets.token_hex(24),
                'REDIS_PASSWORD':secrets.token_hex(24),'MAPBOX_ACCESS_TOKEN':'synthetic-routing-only'}
        for key,value in values.items():
            text=re.sub(r'^'+key+r'=.*$',key+'='+value,text,flags=re.M)
        ENV.write_text(text,encoding='utf-8')
    run(['powershell','-NoProfile','-ExecutionPolicy','Bypass','-File','scripts/init-local.ps1','-EnvFile','.env.load'])
    values={line.split('=',1)[0]:line.split('=',1)[1].strip().strip('"').strip("'") for line in ENV.read_text().splitlines()
            if re.match(r'^[A-Za-z_][A-Za-z0-9_]*=',line)}
    config=json.loads(run(['docker','compose','--env-file','.env.load','-p','eatzy-load','-f','docker-compose.yml','-f','docker-compose.demo.yml','config','--format','json']))
    config['name']='eatzy-load'
    for name,service in config['services'].items():
        if name.startswith('eatzy-'):
            service['container_name']='eatzy-load-'+name.removeprefix('eatzy-')
            # The demo overlay names its env_file explicitly. Replace all effective common values.
            service['environment'].update(values)
            service['environment'].update({'MAPBOX_DIRECTIONS_BASE_URL':'http://routing-fixture:8080/directions/',
                'OPENWEATHERMAP_BASE_URL':'http://routing-fixture:8080','OPENWEATHERMAP_API_KEY':'synthetic-weather-only',
                'JAVA_TOOL_OPTIONS':'-Xms64m -Xmx256m -Xss512k -XX:MaxDirectMemorySize=64m -XX:ReservedCodeCacheSize=64m -XX:ActiveProcessorCount=2'})
            if name!='eatzy-ai-service':
                service['mem_limit']='640m'
                service['cpus']=2
                short=name.removeprefix('eatzy-').removesuffix('-service').upper().replace('-','_')
                if 'INTERNAL_'+short+'_TOKEN' in values:
                    service['environment']['EATZY_INTERNAL_TOKEN']=values['INTERNAL_'+short+'_TOKEN']
        elif name=='demo-db':
            # A load fixture starts with the zero-history baseline, not the curated demo orders.
            service['volumes']=[v for v in service.get('volumes',[]) if v.get('target')!='/seed/eatzy-demo-seed.sql']
            service['environment']['MARIADB_ROOT_PASSWORD']=values['DB_PASSWORD']
            service['mem_limit']='384m'
        elif name=='kafka':
            service['environment']['KAFKA_HEAP_OPTS']='-Xms128m -Xmx256m'
            service['mem_limit']='512m'
        elif name=='zookeeper':
            service['environment']['KAFKA_HEAP_OPTS']='-Xms64m -Xmx96m'
            service['mem_limit']='192m'
        elif name=='redis':service['mem_limit']='128m'
        for port in service.get('ports',[]):
            assert port['host_ip']=='127.0.0.1'
            port['published']=str({'18880':18881,'13327':13328,'18025':18026}[str(port['published'])])
        for volume in service.get('volumes',[]):
            if volume['type']=='bind' and 'eatzy.jks' in volume['source']:
                volume['source']=str(ROOT/'local/load-secrets/eatzy.jks')
    for volume in config.get('volumes',{}).values():
        if 'name' in volume:volume['name']=volume['name'].replace('eatzy-demo','eatzy-load')
    for network in config.get('networks',{}).values():
        if 'name' in network:network['name']='eatzy-load_default'
    config['services']['routing-fixture']={'image':'python:3.12-slim','mem_limit':'64m','cpus':0.5,
        'command':['python','-u','/fixture/saga-fixture-server.py'],
        'volumes':[{'type':'bind','source':str(ROOT/'scripts/saga-fixture-server.py'),'target':'/fixture/saga-fixture-server.py','read_only':True}]}
    assert all(not s.get('container_name','').startswith('eatzy-demo-') for s in config['services'].values())
    assert all(not v.get('name','').startswith('eatzy-demo') for v in config.get('volumes',{}).values())
    COMPOSE.write_text(json.dumps(config,indent=2),encoding='utf-8')
    run(['docker','compose','-p','eatzy-load','-f',str(COMPOSE),'config','--quiet'])
    print('Prepared eatzy-load: isolated keys/credentials/network/volumes; gateway18881, DB13328; routing/weather explicitly stubbed.')

def sql(query):
    return run(['docker','compose','-p','eatzy-load','-f',str(COMPOSE),'exec','-T','demo-db','sh','-c',
                'MYSQL_PWD="$MARIADB_ROOT_PASSWORD" mariadb -uroot -N -r'],query.encode()).decode().strip()

def seed():
    assert sql("SELECT config_value FROM eatzy_system_config_db.system_configuration WHERE config_key='DEMO_DATASET_VERSION';")=='20261126-v1'
    existing=int(sql("SELECT COUNT(*) FROM eatzy_auth_db.users WHERE created_by='DEMO_LOAD_V1';"))
    if existing:raise RuntimeError('Load actors already exist; refusing to reset balances, sessions or stock')
    statements=['START TRANSACTION;']
    for kind,count,template in [('customer',90,18),('driver',8,17)]:
        for index in range(count):
            email=f'demo-load-{kind}-{index:03d}@example.test'
            statements.append(f"INSERT INTO eatzy_auth_db.users(name,password,email,is_active,account_blocked,role_id,created_at,created_by) SELECT 'LOAD {kind} {index:03d}',password,'{email}',1,0,role_id,UTC_TIMESTAMP(),'DEMO_LOAD_V1' FROM eatzy_auth_db.users WHERE id={template};")
            if kind=='customer':
                statements.append("INSERT INTO eatzy_auth_db.customer_profiles(user_id) VALUES(LAST_INSERT_ID());")
            else:
                columns=sql('SHOW COLUMNS FROM eatzy_auth_db.driver_profiles;').splitlines()
                columns=[r.split('\t')[0] for r in columns if r.split('\t')[0]!='id']
                assert all(re.fullmatch('[a-z_]+',c) for c in columns)
                replacements={'user_id':'LAST_INSERT_ID()','completed_trips':'0','average_rating':'0',
                    'reserved_order_id':'NULL','status':"'OFFLINE'",'version':'0',
                    'current_latitude':'10.8827','current_longitude':'106.7814'}
                selection=','.join(replacements.get(c,'`'+c+'`') for c in columns)
                statements.append('INSERT INTO eatzy_auth_db.driver_profiles('+','.join('`'+c+'`' for c in columns)+') SELECT '+selection+' FROM eatzy_auth_db.driver_profiles WHERE user_id=17;')
    statements += ["INSERT INTO eatzy_payment_db.wallets(user_id,balance) SELECT id,10000000 FROM eatzy_auth_db.users WHERE created_by='DEMO_LOAD_V1';",
        "INSERT INTO eatzy_payment_db.wallet_transactions(wallet_id,amount,transaction_type,description,status,balance_after,created_at,transaction_date) SELECT w.id,w.balance,'DEPOSIT','DEMO LOAD ONLY: fictional opening balance','SUCCESS',w.balance,UTC_TIMESTAMP(),UTC_TIMESTAMP() FROM eatzy_payment_db.wallets w JOIN eatzy_auth_db.users u ON u.id=w.user_id WHERE u.created_by='DEMO_LOAD_V1';",
        "UPDATE eatzy_restaurant_db.dishes SET availability_quantity=100000 WHERE id=1;",
        "INSERT INTO eatzy_system_config_db.system_configuration(config_key,config_value) VALUES('DEMO_LOAD_FIXTURE_VERSION','1');",'COMMIT;']
    sql('\n'.join(statements))
    rows=sql("SELECT id,email FROM eatzy_auth_db.users WHERE created_by='DEMO_LOAD_V1' ORDER BY id;")
    actors=[{'userId':int(row.split('\t')[0]),'email':row.split('\t')[1]} for row in rows.splitlines()]
    assert len(actors)==98
    fixture={'baseUrl':'http://127.0.0.1:18881','customers':[a for a in actors if '-customer-' in a['email']],
             'drivers':[a for a in actors if '-driver-' in a['email']],
             'restaurant':{'userId':1,'email':'restaurant@gmail.com'},'admin':{'userId':16,'email':'admin@gmail.com'},
             'dishId':1,'stock':100000,'providerMode':'explicit synthetic routing/weather; no real payment'}
    target=ROOT/'performance/private/demo-load-fixtures.json';target.parent.mkdir(parents=True,exist_ok=True)
    target.write_text(json.dumps(fixture,indent=2),encoding='utf-8')
    print('Seeded90customer +8driver +restaurant/admin =100actors. Fictional funding has matching opening ledger.')

if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--seed',action='store_true');args=parser.parse_args()
    if args.seed:seed()
    else:prepare()

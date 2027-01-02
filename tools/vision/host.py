"""Manual host entry. Pass only a pre-bound loopback socket to the isolated worker."""
import tempfile,os,socket,subprocess,sys
from pathlib import Path
def main():
    if not sys.stderr.isatty() or len(sys.argv)!=2:raise ValueError()
    model=str(Path(sys.argv[1]).resolve(strict=True))
    home=Path(__file__).resolve().parent
    env={k:os.environ[k] for k in ('HOME','PATH','OLLAMA_MODELS') if k in os.environ}
    store=Path(env.get('OLLAMA_MODELS', Path.home()/'.ollama'/'models')).resolve(strict=True)
    if not (store/'manifests').is_dir() or not (store/'blobs').is_dir():raise ValueError()
    with tempfile.TemporaryDirectory() as temp,socket.socket() as listener:
        env.update(HOME=temp,OLLAMA_MODELS=str(store))
        listener.bind(('127.0.0.1',49523))
        listener.listen(2)
        return subprocess.run(['unshare','--user','--map-current-user','--net','--kill-child',
            sys.executable,'-B',str(home/'isolated.py'),model],env=env,stdin=listener).returncode
if __name__=='__main__':sys.exit(main())

"""Explicit manual startup of a dedicated daemon inside a fresh user network namespace."""
import os, subprocess, time
from bridge import isolated,main
if __name__=='__main__':
    isolated()
    subprocess.run(['ip','link','set','lo','up'],check=True,stdin=subprocess.DEVNULL)
    with subprocess.Popen(['ollama','serve'],stdin=subprocess.DEVNULL,
            stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,
            env=dict(os.environ,OLLAMA_NO_CLOUD='1',OLLAMA_HOST='127.0.0.1:11434')) as daemon:
        try:
            import http.client
            for _ in range(60):
                if daemon.poll() is not None:raise SystemExit('Dedicated process exited.')
                client=http.client.HTTPConnection('127.0.0.1',11434,timeout=1)
                try:client.connect();break
                except OSError:time.sleep(.25)
                finally:client.close()
            main()
        except Exception:raise SystemExit('Session closed or provider not eligible.')
        finally:
            daemon.terminate()
            try:daemon.wait(5)
            except subprocess.TimeoutExpired:daemon.kill()

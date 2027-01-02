#!/usr/bin/env python3
"""Prueba la vinculación (Net) con varios equipos en una red simulada. Linux, como root, con iproute2 e iptables.
Antes: ./desktop/build.sh. Uso: sudo desktop/test/red.py
El celular de A reparte la red (es la puerta de enlace); cuelgan de él el PC de A, el PC de B y el celular de B.
Los PC llevan el firewall como Windows en red pública: no entra nada que no sea respuesta a lo que ellos mandaron."""
import os, shutil, subprocess, sys, tempfile, threading, time

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
TMP = tempfile.mkdtemp(prefix="red-")
PART = sys.argv[1] if len(sys.argv) > 1 else ""   # sin argumento: todas las partes, a la vez
DM = "dm" + PART
NS = {"celA": 1, "pcA": 2, "pcB": 3, "celB": 4}
def sh(c, ok=True):
    r = subprocess.run(c, shell=True, capture_output=True, text=True)
    if ok and r.returncode: sys.exit(c + "\n" + r.stderr)
def clean():
    for n in NS: sh(f"ip netns del {DM}-{n}", False)
def network():
    clean()
    for n in NS: sh(f"ip netns add {DM}-{n}"); sh(f"ip -n {DM}-{n} link set lo up")
    sh(f"ip -n {DM}-celA link add br0 type bridge"); sh(f"ip -n {DM}-celA addr add 192.168.43.1/24 brd + dev br0"); sh(f"ip -n {DM}-celA link set br0 up")
    for n, i in NS.items():
        if i == 1: continue
        sh(f"ip link add w netns {DM}-{n} type veth peer name p{i} netns {DM}-celA")
        sh(f"ip -n {DM}-celA link set p{i} master br0 up")
        sh(f"ip -n {DM}-{n} addr add 192.168.43.{i}/24 brd + dev w"); sh(f"ip -n {DM}-{n} link set w up")
        sh(f"ip -n {DM}-{n} route add default via 192.168.43.1")
def firewall(n, answers):
    """answers: también deja entrar respuestas directas a una difusión (lo normal en Windows)."""
    f = f"ip netns exec {DM}-{n} iptables "
    sh(f + "-F INPUT"); sh(f + "-P INPUT DROP"); sh(f + "-A INPUT -i lo -j ACCEPT"); sh(f + "-A INPUT -m conntrack --ctstate ESTABLISHED -j ACCEPT")
    if answers: sh(f + f"-A INPUT -p udp --dport 47831 -d 192.168.43.{NS[n]} -j ACCEPT")

class Node:
    def __init__(s, n, role):
        s.n, s.log = n, []
        env = {k: v for k, v in os.environ.items() if "JAVA" not in k}
        s.p = subprocess.Popen(["ip", "netns", "exec", DM + "-" + n, "env", "COMPUTERNAME=" + n, "java", "--enable-preview", "-Djava.awt.headless=true", "-cp",
            f"{ROOT}/desktop/build/classes:{TMP}/c", "cl.dualmotion.Nodo", f"{TMP}/{n}", role, "pc" if n.startswith("pc") else "cel"],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, bufsize=1, env=env)
        NODES.append(s)
        threading.Thread(target=s.read, daemon=True).start()
    def read(s):
        for l in s.p.stdout: s.log.append(l.strip())
    def do(s, c): s.log.clear(); s.p.stdin.write(c + "\n")
    def has(s, t, secs=15):
        end = time.time() + secs
        while time.time() < end:
            if any(l.startswith(t) for l in list(s.log)): return True
            time.sleep(.1)
        return False
    def sees(s, n, secs=15):
        end = time.time() + secs
        while time.time() < end:
            s.do("ver"); time.sleep(.5)
            if any("[" + n + " " in l for l in list(s.log)): return True
        return False
    def kill(s): s.p.kill(); s.p.wait()

bad = 0
NODES = []
def check(what, ok, *nodes):
    global bad
    print(("bien  " if ok else "MAL   ") + what, flush=True)
    if not ok:
        bad += 1
        for n in nodes: print("   ", n.n, n.log[-8:])

def part1():
    celA, pcA, pcB, celB = Node("celA", "mesa"), Node("pcA", "solo"), Node("pcB", "solo"), Node("celB", "mesa")
    al = [celA, pcA, pcB, celB]
    check("el PC de B ve al celular de B (ninguno reparte la red)", pcB.sees("celB"), pcB)
    check("los celulares ven los dos PC", all(c.sees(p) for c in (celA, celB) for p in ("pcA", "pcB")), celA, celB)
    time.sleep(6)
    check("nadie se conecta sin que lo elijan", not any(l.startswith("conectado") for n in al for l in n.log), *al)
    celB.do("elegir pcB")
    check("el celular de B elige su PC (firewall cerrado): al PC le sale la pregunta", pcB.has("pide celB"), celB, pcB)
    pcB.do("si")
    check("aceptado: quedan conectados", pcB.has("conectado celB") and celB.has("conectado pcB", 3), celB, pcB)
    check("pasan los mensajes en los dos sentidos", pcB.has("msj soy celB", 3) and celB.has("msj soy pcB", 3), celB, pcB)
    pcA.sees("celA"); pcA.do("elegir celA")
    check("el PC de A elige el celular de A: pregunta en el celular", celA.has("pide pcA"), pcA, celA)
    celA.do("si")
    check("las dos parejas a la vez", celA.has("conectado pcA") and pcA.has("conectado celA", 3), pcA, celA)
    celA.do("soltar"); time.sleep(3)
    celA.sees("pcB"); pcB.log.clear(); celA.do("elegir pcB")
    check("pedir un PC ocupado: avisa y no le quita la conexión a B", celA.has("nota «pcB» está conectado") and "suelto" not in pcB.log, celA, pcB)
    celA.sees("pcA"); pcA.log.clear(); celA.do("elegir pcA")
    check("volver a uno ya vinculado: sin preguntar", celA.has("conectado pcA") and "pide celA" not in pcA.log, celA, pcA)
    # se cae y vuelve
    celB.kill(); pcB.log.clear()
    check("el PC nota que el celular se fue", pcB.has("suelto", 20), pcB)
    celB = Node("celB", "mesa")
    check("al volver a abrirlo se reconecta solo, con el suyo", celB.has("conectado pcB", 20), celB, pcB)
    pcB.kill(); time.sleep(1); pcB = Node("pcB", "solo")
    check("y si se reinicia el PC, también", pcB.has("conectado celB", 30), celB, pcB)
    # rechazar
    celB.log.clear(); pcB.do("soltar"); celB.has("suelto"); time.sleep(8)
    check("desconectar a propósito: nadie vuelve a llamar solo", not any(l.startswith("conectado") for l in pcB.log + celB.log), celB, pcB)
    celA.do("soltar"); time.sleep(3); celA.sees("pcB"); celA.do("elegir pcB")
    check("otro celular pide el PC de B: pregunta", pcB.has("pide celA"), celA, pcB)
    pcB.do("no")
    check("rechazado: el celular lo sabe y no se conecta", celA.has("nota «pcB» no aceptó") and not celA.has("conectado", 4), celA, pcB)

def part2():
    # se eligen los dos a la vez
    for i in range(5):
        pcB, celB = Node("pcB", "solo"), Node("celB", "mesa")
        pcB.sees("celB"); celB.sees("pcB"); pcB.do("elegir celB"); celB.do("elegir pcB")
        check(f"se eligen los dos a la vez ({i + 1})", pcB.has("conectado celB") and celB.has("conectado pcB", 5), pcB, celB)
        time.sleep(7)
        check("  y la conexión no se cae", "suelto" not in pcB.log + celB.log, pcB, celB)
        pcB.kill(); celB.kill()
        shutil.rmtree(TMP + "/celB"); shutil.rmtree(TMP + "/pcB")

def part5():
    """Desconectar apenas se reconectó, con llamadas todavía en camino: no puede volver a conectarse solo."""
    pcB, celB = Node("pcB", "solo"), Node("celB", "mesa")
    celB.sees("pcB"); celB.do("elegir pcB"); pcB.has("pide celB"); pcB.do("si"); celB.has("conectado")
    for i in range(4):
        pcB.kill(); time.sleep(5); celB.log.clear(); pcB = Node("pcB", "solo")
        pcB.has("conectado", 30); who = pcB if i % 2 else celB
        pcB.log.clear(); celB.log.clear(); who.do("soltar"); time.sleep(8)
        check(f"desconectar apenas se reconectó ({i + 1})", not any(l.startswith("conectado") for l in pcB.log + celB.log), pcB, celB)
        celB.sees("pcB"); celB.do("elegir pcB"); check("  y al elegirlo vuelve sin preguntar", celB.has("conectado") and "pide celB" not in pcB.log, pcB, celB)

def part3():
    # el programa parte sin red y el WiFi llega después: no hay que reiniciarlo
    sh(f"ip -n {DM}-celB link set w down"); sh(f"ip -n {DM}-pcB link set w down")
    pcB, celB = Node("pcB", "solo"), Node("celB", "mesa")
    time.sleep(5)
    for n in ("celB", "pcB"): sh(f"ip -n {DM}-{n} link set w up")
    sh(f"ip -n {DM}-pcB route replace default via 192.168.43.1")
    check("parten sin red y el WiFi llega después: se ven sin reiniciar", celB.sees("pcB", 20), pcB, celB)
    celB.do("elegir pcB"); check("  y el PC pregunta", pcB.has("pide celB"), pcB, celB); pcB.do("si"); celB.has("conectado")
    sh(f"ip -n {DM}-celB link set w down"); pcB.has("suelto", 25); celB.log.clear(); sh(f"ip -n {DM}-celB link set w up")
    check("se corta el WiFi y vuelve: se reconectan solos", celB.has("conectado pcB", 40), pcB, celB)

def part4():
    # firewall más cerrado: no entra ni la respuesta a una difusión
    firewall("pcB", False)
    pcB, celB = Node("pcB", "solo"), Node("celB", "mesa")
    pcB.do("mirar")
    check("firewall más cerrado: con la lista abierta el PC igual encuentra el celular", pcB.sees("celB", 20), pcB)
    pcB.do("elegir celB"); check("  y pide conectarse", celB.has("pide pcB"), pcB, celB)
    celB.do("si"); check("  y se conectan", pcB.has("conectado celB"), pcB, celB)
    pcB.do("soltar"); time.sleep(2); pcB.do("ip 192.168.43.4")
    check("escribir la IP en el PC", pcB.has("conectado celB"), pcB, celB)
    pcB.do("soltar"); time.sleep(1); pcB.do("ip 192.168.43.77")
    check("una IP donde no hay nadie: avisa", pcB.has("nota No hubo respuesta"), pcB)
    # "Enviar al PC": viene, manda y se va; la segunda vez no pregunta
    pcB.kill(); celB.kill(); shutil.rmtree(TMP + "/celB"); firewall("pcB", True)
    pcB, celB = Node("pcB", "solo"), Node("celB", "envio")
    celB.sees("pcB"); celB.do("elegir pcB"); pcB.has("pide celB"); pcB.do("si")
    check("Enviar al PC: la primera vez se acepta", celB.has("conectado pcB"), pcB, celB)
    celB.kill(); pcB.has("suelto", 20); pcB.log.clear(); celB = Node("celB", "envio")
    check("  la segunda se conecta sin preguntar", celB.has("conectado pcB") and "pide celB" not in pcB.log, pcB, celB)
    # dos teléfonos (principal y extendido)
    pcB.kill(); celB.kill(); shutil.rmtree(TMP + "/celB")
    celA, celB = Node("celA", "view"), Node("celB", "edit")
    celA.sees("celB"); celA.do("elegir celB")
    check("dos teléfonos: el extendido pregunta", celB.has("pide celA"), celA, celB)
    celB.do("si"); check("  y se conectan", celA.has("conectado celB"), celA, celB)
    celB.kill(); celA.has("suelto", 20); celB = Node("celB", "edit")
    check("  y se reconectan solos", celB.has("conectado celA", 20), celA, celB)
    for n in (celA, celB): n.kill()

def one():
    subprocess.run(["javac", "-encoding", "UTF-8", "-nowarn", "--release", "21", "--enable-preview", "-cp", f"{ROOT}/desktop/build/classes", "-d", f"{TMP}/c",
        f"{ROOT}/desktop/test/cl/dualmotion/Nodo.java"], check=True, stderr=subprocess.DEVNULL)
    network()
    firewall("pcA", True); firewall("pcB", True)
    globals()["part" + PART]()

if not PART:
    ps = [subprocess.Popen([sys.executable, os.path.abspath(__file__), str(i)], stdout=subprocess.PIPE, text=True) for i in range(1, 6)]
    out = [p.communicate()[0] for p in ps]
    print("".join(out), end="")
    shutil.rmtree(TMP, True)
    bad = any(p.returncode for p in ps)
    print("Hay fallas" if bad else "Todo bien"); sys.exit(bad)
try: one()
finally:
    for n in NODES: n.kill()
    clean(); shutil.rmtree(TMP, True)
sys.exit(bad > 0)

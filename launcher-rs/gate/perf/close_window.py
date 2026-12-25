#!/usr/bin/env python3
"""Closes the launcher's window the way the window manager's close button does (WM_DELETE_WINDOW over XWayland):
`close_window.py [name part]`. Prints what it found; exit code 1 when there was no such window."""
import ctypes, sys
from ctypes import c_int, c_long, c_ulong, c_char_p, c_void_p, POINTER, byref, Structure, Union

x = ctypes.CDLL('libX11.so.6')
x.XOpenDisplay.restype = c_void_p
x.XInternAtom.restype = c_ulong
x.XDefaultRootWindow.restype = c_ulong


class Msg(Structure):
    _fields_ = [('type', c_int), ('serial', c_ulong), ('send_event', c_int), ('display', c_void_p), ('window', c_ulong),
                ('message_type', c_ulong), ('format', c_int), ('data', c_long * 5)]


class Event(Union):
    _fields_ = [('type', c_int), ('client', Msg), ('pad', c_long * 24)]


want = sys.argv[1] if len(sys.argv) > 1 else 'Velo'
d = x.XOpenDisplay(None)
if not d:
    print('no X display'); sys.exit(2)
root = x.XDefaultRootWindow(c_void_p(d))
root_r, parent_r, kids, n = c_ulong(), c_ulong(), POINTER(c_ulong)(), c_int()
x.XQueryTree(c_void_p(d), c_ulong(root), byref(root_r), byref(parent_r), byref(kids), byref(n))
found = False
for i in range(n.value):
    name = c_char_p()
    if x.XFetchName(c_void_p(d), c_ulong(kids[i]), byref(name)) and name.value and want.encode() in name.value:
        e = Event()
        e.client.type = 33  # ClientMessage
        e.client.window = kids[i]
        e.client.message_type = x.XInternAtom(c_void_p(d), b'WM_PROTOCOLS', 0)
        e.client.format = 32
        e.client.data[0] = x.XInternAtom(c_void_p(d), b'WM_DELETE_WINDOW', 0)
        e.client.data[1] = 0
        x.XSendEvent(c_void_p(d), c_ulong(kids[i]), 0, c_long(0), byref(e))
        print('closed', name.value.decode())
        found = True
x.XSync(c_void_p(d), 0)
sys.exit(0 if found else 1)

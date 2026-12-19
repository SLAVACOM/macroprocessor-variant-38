M MACRO K=1
L: BYTE 'L;abc', "L $K;MiX" ; comment
BYTE 'A''b;C', $K
JMP L
MEND
M

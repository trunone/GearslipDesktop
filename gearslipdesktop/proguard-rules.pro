# R8 shrinks the release build; these keep what it can't see being used.

# Names stay readable, so stack traces in shared logs need no mapping file. Shrinking does
# the real work on size.
-dontobfuscate

# Shizuku starts the shell service in its own process by class name, with no caller R8 can see.
-keep class com.github.trunone.gearslipdesktop.shizuku.ShellService { <init>(...); *; }

from getpass import getpass
from argon2 import PasswordHasher
p = getpass("Admin password (14+ chars): ")
if p != getpass("Confirm password: ") or len(p) < 14: raise SystemExit("Passwords must match and be at least 14 characters")
print(PasswordHasher(time_cost=3, memory_cost=65536, parallelism=2).hash(p))

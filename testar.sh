#!/usr/bin/env bash
set -euo pipefail
PROJECT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
banco=1
gui=1
oficial=0
config=""
for argumento in "$@"; do
    case "$argumento" in
        --sem-banco) banco=0 ;;
        --sem-gui) gui=0 ;;
        --oficial) oficial=1 ;;
        --help|-h)
            echo 'Uso: ./testar.sh [--sem-banco] [--sem-gui] [--oficial] [config/mysql-test.properties]'
            exit 0 ;;
        -*)
            echo "Opção desconhecida: $argumento" >&2
            exit 2 ;;
        *)
            if [[ -n "$config" ]]; then echo 'Informe apenas um arquivo de configuração.' >&2; exit 2; fi
            config="$argumento" ;;
    esac
done
if (( oficial && !banco )); then echo 'O testador oficial precisa do banco de testes.' >&2; exit 2; fi
config="${config:-config/mysql-test.properties}"
"$PROJECT_DIR/build.sh" --classes-only
cd -- "$PROJECT_DIR"
mkdir -p build/test-classes
sources=("$PROJECT_DIR"/src/test/java/br/edu/utfpr/sd/ep1/*.java)
javac --release 17 -Xlint:all,-classfile -encoding UTF-8 -cp 'build/classes:lib/*' -d build/test-classes "${sources[@]}"
executar() {
    local classe="$1"
    shift
    java -cp 'build/classes:build/test-classes:lib/*' "br.edu.utfpr.sd.ep1.$classe" "$@"
}

executar TesteArquivo
executar TesteEp1
executar TesteComunicacao
if (( banco )); then
    executar TesteEp2 "$config"
    executar TesteEp3 "$config"
    executar TesteProtocolo211 "$config"
    executar TesteConcorrenciaEp3 "$config"
fi
if (( gui )); then
    executar TesteGui
    if (( banco )); then
        executar TesteAplicacao "$config"
        executar TesteGuiEp2 "$config"
        executar TesteGuiEp3 "$config"
    fi
fi
if (( oficial )); then python3 tools/testar-protocolo.py "$config"; fi

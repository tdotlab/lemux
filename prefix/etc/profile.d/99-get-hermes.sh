# First login after install: offer Hermes (bin/get-hermes). Asks again on the next login if
# the install fails; answering n stops the question for good.
if [ -t 0 ] && [ ! -e "$PREFIX/var/lib/lmxlab/get-hermes.done" ] && ! command -v hermes >/dev/null 2>&1; then
	printf 'Install Hermes now? About 200 MB to download. [Y/n] '
	read -r _lmx_answer
	case $_lmx_answer in
	n* | N*)
		mkdir -p "$PREFIX/var/lib/lmxlab" && touch "$PREFIX/var/lib/lmxlab/get-hermes.done"
		echo "Skipped. Run get-hermes any time."
		;;
	*) get-hermes ;;
	esac
	unset _lmx_answer
fi
